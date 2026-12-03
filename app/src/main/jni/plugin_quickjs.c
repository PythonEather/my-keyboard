#include <jni.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <time.h>

#include "quickjs/quickjs.h"

enum RunMode { BOOTSTRAP, EVAL, DISPATCH };

typedef struct {
    JSRuntime *runtime;
    JSContext *context;
    JSValue dispatcher;
    JNIEnv *env;
    jobject owner;
    jmethodID dispatch_host;
    int64_t deadline;
    int depth;
    int interrupted;
} PluginRuntime;

static int64_t monotonic_ms(void) {
    struct timespec time;
    clock_gettime(CLOCK_MONOTONIC, &time);
    return (int64_t)time.tv_sec * 1000 + time.tv_nsec / 1000000;
}

static int check_deadline(JSRuntime *runtime, void *opaque) {
    (void)runtime;
    PluginRuntime *plugin = opaque;
    if (monotonic_ms() >= plugin->deadline) plugin->interrupted = 1;
    return plugin->interrupted;
}

static JSValue string_from_bytes(JSContext *ctx, JNIEnv *env, jbyteArray bytes) {
    jsize length = (*env)->GetArrayLength(env, bytes);
    jbyte *data = (*env)->GetByteArrayElements(env, bytes, NULL);
    if (!data) return JS_ThrowOutOfMemory(ctx);
    JSValue result = JS_NewStringLen(ctx, (const char *)data, length);
    (*env)->ReleaseByteArrayElements(env, bytes, data, JNI_ABORT);
    return result;
}

/*
 * 12.1.0 alpha 26: number lists cross to the keyboard as raw bytes. The bridge (plugin-bridge.js) puts the lists of a call in a
 * third argument: kind letter, buffer, kind letter, buffer ... The payload that reaches the keyboard is the JSON text, then for
 * each list U+0002 (one byte, 0x02), the kind letter, the number of bytes in decimal, ":" and the bytes. The older text form
 * (U+0001 and one character per byte) is still sent when the switch "Raw bytes for QuickJS number lists" is off.
 */
#define RAW_MAX_NUMBERS 100000
#define RAW_MAX_PARTS 4096
#define PAYLOAD_LIMIT (16 * 1024 * 1024)

static void free_numbers(JSRuntime *runtime, void *opaque, void *data) {
    (void)runtime;
    (void)opaque;
    free(data);
}

// __materialBoardPack(list): a plain list of numbers as an ArrayBuffer of doubles (little-endian on every phone the bridge
// enables this for), or undefined when the value is not a list made only of numbers; the bridge then encodes it as usual.
static JSValue pack_numbers(JSContext *ctx, JSValueConst self, int argc, JSValueConst *argv) {
    (void)self;
    if (argc < 1 || JS_IsArray(ctx, argv[0]) != 1) return JS_UNDEFINED;
    JSValue length_value = JS_GetPropertyStr(ctx, argv[0], "length");
    int64_t length = 0;
    int bad = JS_ToInt64(ctx, &length, length_value) < 0;
    JS_FreeValue(ctx, length_value);
    if (bad) return JS_EXCEPTION;
    if (length < 0) return JS_UNDEFINED;
    size_t count = length < RAW_MAX_NUMBERS ? (size_t)length : RAW_MAX_NUMBERS;
    double *numbers = malloc(count ? count * sizeof(double) : 1);
    if (!numbers) return JS_ThrowOutOfMemory(ctx);
    for (size_t i = 0; i < count; i++) {
        JSValue item = JS_GetPropertyUint32(ctx, argv[0], (uint32_t)i);
        double value;
        if (JS_IsException(item)) {
            free(numbers);
            return item;
        }
        if (!JS_IsNumber(item) || JS_ToFloat64(ctx, &value, item) < 0) {
            JS_FreeValue(ctx, item);
            free(numbers);
            return JS_UNDEFINED;
        }
        JS_FreeValue(ctx, item);
        numbers[i] = value;
    }
    JSValue buffer = JS_NewArrayBuffer(ctx, (uint8_t *)numbers, count * sizeof(double), free_numbers, NULL, 0);
    if (JS_IsException(buffer)) free(numbers);
    return buffer;
}

typedef struct {
    char kind;
    const uint8_t *data;
    size_t length;
    JSValue owner; // the ArrayBuffer behind a typed array: kept until the bytes are copied
    int has_owner;
    char header[32];
    int header_length;
} RawPart;

static void release_parts(JSContext *ctx, RawPart *parts, size_t count) {
    for (size_t i = 0; i < count; i++) {
        if (parts[i].has_owner) JS_FreeValue(ctx, parts[i].owner);
    }
    free(parts);
}

// The lists of one call: [kind, buffer, kind, buffer ...]. A kind "d" is an ArrayBuffer from pack_numbers, any other is a
// Float32Array, Float64Array or Int32Array. Returns the number of parts, or -1 with an exception set.
static int collect_parts(JSContext *ctx, JSValueConst list, RawPart **out) {
    *out = NULL;
    if (JS_IsArray(ctx, list) != 1) {
        JS_ThrowTypeError(ctx, "Invalid host call");
        return -1;
    }
    JSValue length_value = JS_GetPropertyStr(ctx, list, "length");
    int64_t length = 0;
    int bad = JS_ToInt64(ctx, &length, length_value) < 0;
    JS_FreeValue(ctx, length_value);
    if (bad) return -1;
    if (length < 0 || length % 2 != 0 || length / 2 > RAW_MAX_PARTS) {
        JS_ThrowTypeError(ctx, "Invalid host call");
        return -1;
    }
    size_t count = (size_t)(length / 2);
    if (count == 0) return 0;
    RawPart *parts = calloc(count, sizeof(RawPart));
    if (!parts) {
        JS_ThrowOutOfMemory(ctx);
        return -1;
    }
    for (size_t i = 0; i < count; i++) {
        JSValue kind_value = JS_GetPropertyUint32(ctx, list, (uint32_t)(2 * i));
        JSValue object = JS_GetPropertyUint32(ctx, list, (uint32_t)(2 * i + 1));
        const char *kind = JS_IsString(kind_value) ? JS_ToCString(ctx, kind_value) : NULL;
        JS_FreeValue(ctx, kind_value);
        int ok = kind && kind[0] && !kind[1];
        if (ok) parts[i].kind = kind[0];
        if (kind) JS_FreeCString(ctx, kind);
        size_t size = 0;
        if (ok && parts[i].kind == 'd') {
            uint8_t *data = JS_GetArrayBuffer(ctx, &size, object);
            if (!data) {
                JS_FreeValue(ctx, object);
                release_parts(ctx, parts, i);
                return -1;
            }
            parts[i].data = data;
            parts[i].length = size;
            parts[i].owner = object;
            parts[i].has_owner = 1;
        } else if (ok && (parts[i].kind == 'D' || parts[i].kind == 'F' || parts[i].kind == 'I')) {
            size_t offset = 0, bytes = 0, per_element = 0;
            JSValue buffer = JS_GetTypedArrayBuffer(ctx, object, &offset, &bytes, &per_element);
            JS_FreeValue(ctx, object);
            if (JS_IsException(buffer)) {
                release_parts(ctx, parts, i);
                return -1;
            }
            uint8_t *data = JS_GetArrayBuffer(ctx, &size, buffer);
            if (!data || offset > size || bytes > size - offset) {
                if (data) JS_ThrowRangeError(ctx, "Invalid typed array");
                JS_FreeValue(ctx, buffer);
                release_parts(ctx, parts, i);
                return -1;
            }
            parts[i].data = data + offset;
            parts[i].length = bytes;
            parts[i].owner = buffer;
            parts[i].has_owner = 1;
        } else {
            JS_FreeValue(ctx, object);
            JS_ThrowTypeError(ctx, "Invalid host call");
            release_parts(ctx, parts, i);
            return -1;
        }
    }
    *out = parts;
    return (int)count;
}

static jbyteArray payload_with_parts(JSContext *ctx, JNIEnv *env, const char *json, size_t json_length, JSValueConst list) {
    RawPart *parts = NULL;
    int count = collect_parts(ctx, list, &parts);
    if (count < 0) return NULL;
    size_t total = json_length;
    for (int i = 0; i < count; i++) {
        parts[i].header_length = snprintf(parts[i].header, sizeof(parts[i].header), "%c%c%zu:", 2, parts[i].kind, parts[i].length);
        total += (size_t)parts[i].header_length + parts[i].length;
        if (total > PAYLOAD_LIMIT) {
            release_parts(ctx, parts, (size_t)count);
            JS_ThrowRangeError(ctx, "Plugin data exceeds 16 MiB");
            return NULL;
        }
    }
    jbyteArray payload = (*env)->NewByteArray(env, (jsize)total);
    if (!payload) {
        release_parts(ctx, parts, (size_t)count);
        JS_ThrowOutOfMemory(ctx);
        return NULL;
    }
    jsize at = 0;
    (*env)->SetByteArrayRegion(env, payload, at, (jsize)json_length, (const jbyte *)json);
    at += (jsize)json_length;
    for (int i = 0; i < count; i++) {
        (*env)->SetByteArrayRegion(env, payload, at, parts[i].header_length, (const jbyte *)parts[i].header);
        at += parts[i].header_length;
        if (parts[i].length) (*env)->SetByteArrayRegion(env, payload, at, (jsize)parts[i].length, (const jbyte *)parts[i].data);
        at += (jsize)parts[i].length;
    }
    release_parts(ctx, parts, (size_t)count);
    if ((*env)->ExceptionCheck(env)) {
        (*env)->DeleteLocalRef(env, payload);
        JS_ThrowOutOfMemory(ctx);
        return NULL;
    }
    return payload;
}

static JSValue dispatch_host_inner(JSContext *ctx, JSValueConst self, int argc, JSValueConst *argv) {
    (void)self;
    PluginRuntime *plugin = JS_GetContextOpaque(ctx);
    JNIEnv *env = plugin->env;
    int32_t id;
    if ((argc != 2 && argc != 3) || JS_ToInt32(ctx, &id, argv[0]) < 0) {
        return JS_ThrowTypeError(ctx, "Invalid host call");
    }
    size_t length;
    const char *json = JS_ToCStringLen(ctx, &length, argv[1]);
    if (!json) return JS_EXCEPTION;
    if (length > PAYLOAD_LIMIT) {
        JS_FreeCString(ctx, json);
        return JS_ThrowRangeError(ctx, "Plugin data exceeds 16 MiB");
    }
    jbyteArray payload;
    if (argc == 3 && !JS_IsUndefined(argv[2])) {
        payload = payload_with_parts(ctx, env, json, length, argv[2]);
        JS_FreeCString(ctx, json);
        if (!payload) return JS_EXCEPTION;
    } else {
        payload = (*env)->NewByteArray(env, (jsize)length);
        if (payload) (*env)->SetByteArrayRegion(env, payload, 0, (jsize)length, (const jbyte *)json);
        JS_FreeCString(ctx, json);
        if (!payload || (*env)->ExceptionCheck(env)) return JS_ThrowOutOfMemory(ctx);
    }

    jbyteArray response = (*env)->CallObjectMethod(env, plugin->owner, plugin->dispatch_host, id, payload);
    (*env)->DeleteLocalRef(env, payload);
    if (!response || (*env)->ExceptionCheck(env)) return JS_ThrowInternalError(ctx, "Host call failed");
    JSValue result = string_from_bytes(ctx, env, response);
    (*env)->DeleteLocalRef(env, response);
    return result;
}

// Time spent inside the keyboard (parsing a mesh, building an overlay) is not script time. The deadline is pushed back
// by as long as the host call took, so only the plugin's own running time can trigger the "too long" stop.
static JSValue dispatch_host(JSContext *ctx, JSValueConst self, int argc, JSValueConst *argv) {
    PluginRuntime *plugin = JS_GetContextOpaque(ctx);
    int64_t started = monotonic_ms();
    JSValue result = dispatch_host_inner(ctx, self, argc, argv);
    plugin->deadline += monotonic_ms() - started;
    return result;
}

JNIEXPORT jlong JNICALL
Java_com_expressive_keyboard_QuickJsPluginRuntime_nativeCreate(JNIEnv *env, jobject owner) {
    jclass cls = (*env)->GetObjectClass(env, owner);
    jmethodID dispatch = (*env)->GetMethodID(env, cls, "dispatchHost", "(I[B)[B");
    if (!dispatch) return 0;
    PluginRuntime *plugin = calloc(1, sizeof(*plugin));
    if (!plugin) return 0;
    plugin->runtime = JS_NewRuntime();
    if (!plugin->runtime) {
        free(plugin);
        return 0;
    }
    JS_SetMemoryLimit(plugin->runtime, 256 * 1024 * 1024);
    /* A higher first threshold: big mods (maps, games) used to trigger a full cycle collection every few hundred KB while loading */
    JS_SetGCThreshold(plugin->runtime, 8 * 1024 * 1024);
    JS_SetMaxStackSize(plugin->runtime, 256 * 1024);
    JS_SetInterruptHandler(plugin->runtime, check_deadline, plugin);
    plugin->context = JS_NewContext(plugin->runtime);
    if (!plugin->context) {
        JS_FreeRuntime(plugin->runtime);
        free(plugin);
        return 0;
    }
    JS_SetContextOpaque(plugin->context, plugin);
    plugin->dispatch_host = dispatch;
    plugin->dispatcher = JS_UNDEFINED;
    return (jlong)(intptr_t)plugin;
}

static JSValue evaluate(PluginRuntime *plugin, JNIEnv *env, jint mode, jbyteArray code, jstring filename) {
    JSContext *ctx = plugin->context;
    if (mode == DISPATCH) {
        JSValue request = string_from_bytes(ctx, env, code);
        if (JS_IsException(request)) return request;
        JSValue result = JS_Call(ctx, plugin->dispatcher, JS_UNDEFINED, 1, &request);
        JS_FreeValue(ctx, request);
        return result;
    }
    if (mode == BOOTSTRAP) {
        JSValue global = JS_GetGlobalObject(ctx);
        int set = JS_SetPropertyStr(ctx, global, "__materialBoardHost",
                                   JS_NewCFunction(ctx, dispatch_host, "", 2));
        JS_FreeValue(ctx, global);
        if (set < 0) return JS_EXCEPTION;
        global = JS_GetGlobalObject(ctx);
        set = JS_SetPropertyStr(ctx, global, "__materialBoardPack", JS_NewCFunction(ctx, pack_numbers, "", 1));
        JS_FreeValue(ctx, global);
        if (set < 0) return JS_EXCEPTION;
    }

    jsize length = (*env)->GetArrayLength(env, code);
    // JS_Eval requires a trailing NUL even when a byte count is supplied.
    char *source = malloc((size_t)length + 1);
    if (!source) return JS_ThrowOutOfMemory(ctx);
    (*env)->GetByteArrayRegion(env, code, 0, length, (jbyte *)source);
    source[length] = '\0';
    const char *name = (*env)->GetStringUTFChars(env, filename, NULL);
    JSValue result = name ? JS_Eval(ctx, source, length, name, JS_EVAL_TYPE_GLOBAL) : JS_ThrowOutOfMemory(ctx);
    if (name) (*env)->ReleaseStringUTFChars(env, filename, name);
    free(source);
    return result;
}

static jbyteArray response_bytes(JNIEnv *env, int failed, const char *text, size_t length) {
    jbyteArray response = (*env)->NewByteArray(env, (jsize)length + 1);
    if (!response) return NULL;
    jbyte status = failed;
    (*env)->SetByteArrayRegion(env, response, 0, 1, &status);
    if (length) (*env)->SetByteArrayRegion(env, response, 1, (jsize)length, (const jbyte *)text);
    return response;
}

JNIEXPORT jbyteArray JNICALL
Java_com_expressive_keyboard_QuickJsPluginRuntime_nativeRun(
        JNIEnv *env, jobject owner, jlong handle, jint mode, jbyteArray code, jstring filename, jlong budget) {
    PluginRuntime *plugin = (PluginRuntime *)(intptr_t)handle;
    JSContext *ctx = plugin->context;
    int nested = plugin->depth++;
    int64_t previous_deadline = plugin->deadline;
    int previous_interrupt = plugin->interrupted;
    plugin->deadline = monotonic_ms() + budget;
    if (!nested) {
        plugin->env = env;
        plugin->owner = owner;
        plugin->interrupted = 0;
        JS_UpdateStackTop(plugin->runtime);
    } else if (previous_deadline < plugin->deadline) {
        plugin->deadline = previous_deadline;
    }

    JSValue result = evaluate(plugin, env, mode, code, filename);
    JSContext *error_ctx = ctx;
    int failed = JS_IsException(result);
    if (!failed && mode == BOOTSTRAP) {
        plugin->dispatcher = JS_DupValue(ctx, result);
    }
    if (!failed && !nested && !(*env)->ExceptionCheck(env)) {
        while (JS_IsJobPending(plugin->runtime) && !check_deadline(plugin->runtime, plugin)) {
            if (JS_ExecutePendingJob(plugin->runtime, &error_ctx) < 0) {
                failed = 1;
                break;
            }
            if ((*env)->ExceptionCheck(env)) break;
        }
    }

    jbyteArray response = NULL;
    if (!check_deadline(plugin->runtime, plugin) && !(*env)->ExceptionCheck(env)) {
        if (failed) {
            JSValue error = JS_GetException(error_ctx);
            size_t length = 0;
            const char *message = JS_ToCStringLen(error_ctx, &length, error);
            if (message) {
                response = response_bytes(env, 1, message, length);
                JS_FreeCString(error_ctx, message);
            } else if (!plugin->interrupted) {
                const char *fallback = "QuickJS execution failed";
                response = response_bytes(env, 1, fallback, strlen(fallback));
            }
            JS_FreeValue(error_ctx, error);
        } else if (mode == DISPATCH) {
            size_t length = 0;
            const char *json = JS_ToCStringLen(ctx, &length, result);
            if (json) {
                response = response_bytes(env, 0, json, length);
                JS_FreeCString(ctx, json);
            }
        } else {
            response = response_bytes(env, 0, "", 0);
        }
    } else if (failed) {
        JS_FreeValue(error_ctx, JS_GetException(error_ctx));
    }
    JS_FreeValue(ctx, result);
    plugin->depth--;
    plugin->interrupted = previous_interrupt;
    plugin->deadline = previous_deadline;
    if (!nested) {
        plugin->owner = NULL;
        plugin->env = NULL;
    }
    return response;
}

JNIEXPORT void JNICALL
Java_com_expressive_keyboard_QuickJsPluginRuntime_nativeClose(JNIEnv *env, jobject owner, jlong handle) {
    (void)env;
    (void)owner;
    PluginRuntime *plugin = (PluginRuntime *)(intptr_t)handle;
    JS_FreeValue(plugin->context, plugin->dispatcher);
    JS_FreeContext(plugin->context);
    JS_FreeRuntime(plugin->runtime);
    free(plugin);
}
