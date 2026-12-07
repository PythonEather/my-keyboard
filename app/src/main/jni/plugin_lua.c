#include <jni.h>
#include <math.h>
#include <pthread.h>
#include <stdint.h>
#include <stdlib.h>
#include <string.h>
#include <time.h>

#include "lua/lua.h"
#include "lua/lauxlib.h"
#include "lua/lualib.h"
#include "lua_profile.h"   /* 12.1.0 beta 18: the sampling profiler (Diagnostics -> Performance -> Lua profiler) */

/* lua_helpers.c (12.1.0 alpha 21) */
int kbh_json_decode(lua_State *L);
int kbh_open(lua_State *L);

/*
 * Lua 5.5 for plugins. Same contract as plugin_quickjs.c for source text (the Kotlin side hands over source and gets
 * [status byte][text] back), but VALUES no longer travel as JSON text: Lua tables, strings and numbers are converted
 * straight to Java objects and back through JNI.
 *
 * Java side of the wire (see LuaPluginRuntime.kt):
 *   null / String / Boolean / Double     as they are (Lua integers and floats both become Double)
 *   Object[]                             a list (Lua table whose keys are exactly 1..n)
 *   LuaMap(flat)                         a table: flat = key0, value0, key1, value1, ... (String keys)
 *   LuaHostRef(id, name)                 a Kotlin function, seen from Lua as a callable
 *   LuaFnRef(id)                         a Lua function, kept in a registry table and called back by id
 *   LuaJsonText(text)                    JSON text that Lua parses into plain tables (kb.json.decode rules)
 *   LuaHostError(message)                returned by dispatchHost when the Kotlin function threw
 *
 * Safety: only base/coroutine/table/string/utf8/math are opened (no io, os, debug, package), memory is capped,
 * and a count hook stops scripts that run past the deadline. After a stop the hook fires on EVERY instruction, so a
 * script cannot keep running by wrapping the endless loop in pcall. Table conversion runs in C, where that hook
 * cannot fire, so it checks the deadline itself.
 *
 * Every conversion runs inside lua_pcall (a Lua error here must never reach an unprotected longjmp), and none of
 * them calls metamethods (no __pairs, __len or __tostring), so a plugin cannot run code in the middle of one.
 */

enum RunMode { BOOTSTRAP, EVAL };

#define MEMORY_LIMIT (256u * 1024u * 1024u)   /* the limit when Kotlin does not pass one (12.1.0 alpha 29: it scales it to the device) */
#define HOOK_COUNT 10000
#define DEADLINE_EVERY 2048                 /* 12.1.0 alpha 29: calls and jumps back between two reads of the clock (see lua_kbsetdeadline) */
#define OPT_FAST_DEADLINE 1                 /* options of nativeCreate */
#define OPT_POOL 2
/* 12.1.0 alpha 29: blocks of up to POOL_MAX bytes (most of what a script allocates: tables, strings, closures) are cut from 32 KiB chunks and
 * kept on a free list per size when they are freed. No header per block, no call to malloc and free. The chunks go back at nativeClose. */
#define POOL_MAX 256
#if UINTPTR_MAX > 0xFFFFFFFFu
#define POOL_GRAIN 16                       /* Lua's userdata is aligned for long double: 16 on a 64-bit phone */
#else
#define POOL_GRAIN 8
#endif
#define POOL_CLASSES (POOL_MAX / POOL_GRAIN)
#define POOL_CHUNK (32u * 1024u)
#define POOL_HEADER 16u
#define DATA_LIMIT (16u * 1024u * 1024u)   /* string bytes per host call or result */
#define DATA_NODES 6000000u                 /* values (numbers, strings, tables) per host call or result */
#define MAX_DEPTH 32                        /* nesting converted from Lua; deeper values become nil */
#define MAX_JAVA_DEPTH 64

typedef struct {
    lua_State *L;
    JNIEnv *env;
    jobject owner;
    jmethodID dispatch_host;
    int64_t deadline;
    int depth;
    int interrupted;
    int bridge_install;       /* registry reference: install(bindings) from plugin-bridge.lua */
    int bridge_json;          /* registry reference: jsonDecode(text) from plugin-bridge.lua */
    int callbacks;            /* registry reference of the table id -> Lua function handed to Kotlin */
    lua_Integer next_callback;
    size_t used;
    int packed;               /* 1: a list of 8 or more numbers crosses to Kotlin as one double[] (see numbers_to_java) */
    int native_json;          /* 1: kb.json.decode and the JSON values from Kotlin use the C parser (lua_helpers.c) instead of the Lua one */
    int native_noise;         /* 1: kb.noise (hash, value, fbm, ridged in C, lua_helpers.c) is installed (12.1.0 alpha 27) */
    int fast_deadline;        /* 1: the VM checks the deadline at calls and jumps back, there is no count hook (12.1.0 alpha 29) */
    int pool;                 /* 1: small blocks come from the pool below */
    size_t limit;             /* memory limit in bytes */
    void *pool_free[POOL_CLASSES];   /* free blocks, one list per size */
    void *pool_chunks;        /* every chunk, linked through its first word */
    char *pool_cur, *pool_end;       /* unused rest of the newest chunk */
    /* 12.1.0 alpha 7: the arguments of a host call travel as three flat arrays instead of one JNI call per value (see wire_encode) */
    int wire;                 /* 1: use the flat arrays */
    jmethodID dispatch_wire;
    unsigned char *wbuf;      /* structure: tags, counts, lengths */
    size_t wlen, wcap;
    double *wnum;             /* every number, in reading order */
    size_t nlen, ncap;
    jchar *wchr;              /* every string, as UTF-16, in reading order */
    size_t clen, ccap;
    jbyteArray jbytes;        /* the same arrays on the Java side, reused from call to call (global references) */
    jdoubleArray jnums;
    jcharArray jchars;
    jsize jbytes_cap, jnums_cap, jchars_cap;
    LuaProf *prof;            /* 12.1.0 beta 18: the profiler, NULL while it is off */
} PluginRuntime;

/* ------------------------------------------------------------------ JNI lookups (once per process) */

typedef struct {
    int ready;
    jclass object, object_array, string, number, boolean_, illegal_state;
    jclass map, host_ref, fn_ref, json_text, host_error;
    jobject bool_true, bool_false;
    jmethodID double_value_of, number_double_value, boolean_value;
    jmethodID map_init, fn_ref_init, illegal_state_init;
    jfieldID map_flat, host_id, host_name, fn_id, json_text_field, error_message;
    jclass double_, double_array;
} Jni;

static Jni J;
static pthread_mutex_t jni_lock = PTHREAD_MUTEX_INITIALIZER;

static jclass global_class(JNIEnv *env, const char *name) {
    jclass local = (*env)->FindClass(env, name);
    if (!local) return NULL;
    jclass global = (jclass)(*env)->NewGlobalRef(env, local);
    (*env)->DeleteLocalRef(env, local);
    return global;
}

static int jni_init(JNIEnv *env) {
    int ok = 0;
    pthread_mutex_lock(&jni_lock);
    if (J.ready) {
        pthread_mutex_unlock(&jni_lock);
        return 1;
    }
    Jni j;
    memset(&j, 0, sizeof(j));
    j.object = global_class(env, "java/lang/Object");
    j.object_array = global_class(env, "[Ljava/lang/Object;");
    j.string = global_class(env, "java/lang/String");
    j.number = global_class(env, "java/lang/Number");
    j.double_ = global_class(env, "java/lang/Double");
    j.double_array = global_class(env, "[D");
    j.boolean_ = global_class(env, "java/lang/Boolean");
    j.illegal_state = global_class(env, "java/lang/IllegalStateException");
    j.map = global_class(env, "com/expressive/keyboard/LuaMap");
    j.host_ref = global_class(env, "com/expressive/keyboard/LuaHostRef");
    j.fn_ref = global_class(env, "com/expressive/keyboard/LuaFnRef");
    j.json_text = global_class(env, "com/expressive/keyboard/LuaJsonText");
    j.host_error = global_class(env, "com/expressive/keyboard/LuaHostError");
    if (!j.object || !j.object_array || !j.double_array || !j.string || !j.number || !j.double_ || !j.boolean_ || !j.illegal_state ||
        !j.map || !j.host_ref || !j.fn_ref || !j.json_text || !j.host_error) goto done;

    j.double_value_of = (*env)->GetStaticMethodID(env, j.double_, "valueOf", "(D)Ljava/lang/Double;");
    j.number_double_value = (*env)->GetMethodID(env, j.number, "doubleValue", "()D");
    j.boolean_value = (*env)->GetMethodID(env, j.boolean_, "booleanValue", "()Z");
    j.map_init = (*env)->GetMethodID(env, j.map, "<init>", "([Ljava/lang/Object;)V");
    j.fn_ref_init = (*env)->GetMethodID(env, j.fn_ref, "<init>", "(I)V");
    j.illegal_state_init = (*env)->GetMethodID(env, j.illegal_state, "<init>", "(Ljava/lang/String;)V");
    j.map_flat = (*env)->GetFieldID(env, j.map, "flat", "[Ljava/lang/Object;");
    j.host_id = (*env)->GetFieldID(env, j.host_ref, "id", "I");
    j.host_name = (*env)->GetFieldID(env, j.host_ref, "name", "Ljava/lang/String;");
    j.fn_id = (*env)->GetFieldID(env, j.fn_ref, "id", "I");
    j.json_text_field = (*env)->GetFieldID(env, j.json_text, "text", "Ljava/lang/String;");
    j.error_message = (*env)->GetFieldID(env, j.host_error, "message", "Ljava/lang/String;");
    if (!j.double_value_of || !j.number_double_value || !j.boolean_value || !j.map_init || !j.fn_ref_init ||
        !j.illegal_state_init || !j.map_flat || !j.host_id || !j.host_name || !j.fn_id || !j.json_text_field ||
        !j.error_message) goto done;

    jfieldID true_field = (*env)->GetStaticFieldID(env, j.boolean_, "TRUE", "Ljava/lang/Boolean;");
    jfieldID false_field = (*env)->GetStaticFieldID(env, j.boolean_, "FALSE", "Ljava/lang/Boolean;");
    if (!true_field || !false_field) goto done;
    jobject t = (*env)->GetStaticObjectField(env, j.boolean_, true_field);
    jobject f = (*env)->GetStaticObjectField(env, j.boolean_, false_field);
    if (!t || !f) goto done;
    j.bool_true = (*env)->NewGlobalRef(env, t);
    j.bool_false = (*env)->NewGlobalRef(env, f);
    (*env)->DeleteLocalRef(env, t);
    (*env)->DeleteLocalRef(env, f);
    if (!j.bool_true || !j.bool_false) goto done;

    j.ready = 1;
    J = j;
    ok = 1;
done:
    pthread_mutex_unlock(&jni_lock);
    return ok;
}

/* ------------------------------------------------------------------ runtime plumbing */

static int64_t monotonic_ms(void) {
    struct timespec time;
    clock_gettime(CLOCK_MONOTONIC, &time);
    return (int64_t)time.tv_sec * 1000 + time.tv_nsec / 1000000;
}

static void *limited_alloc(void *ud, void *ptr, size_t osize, size_t nsize) {
    PluginRuntime *plugin = ud;
    if (nsize == 0) {
        if (ptr) plugin->used -= osize;
        free(ptr);
        return NULL;
    }
    size_t old = ptr ? osize : 0;   /* with a NULL block osize is a type tag, not a size */
    if (plugin->used - old + nsize > plugin->limit) return NULL;
    void *block = realloc(ptr, nsize);
    if (block) plugin->used = plugin->used - old + nsize;
    return block;
}

#define POOL_CLASS(size) (((size) + POOL_GRAIN - 1) / POOL_GRAIN - 1)

static void *pool_take(PluginRuntime *plugin, size_t cls) {
    void *free_block = plugin->pool_free[cls];
    if (free_block) {
        plugin->pool_free[cls] = *(void **)free_block;
        return free_block;
    }
    size_t size = (cls + 1) * POOL_GRAIN;
    if ((size_t)(plugin->pool_end - plugin->pool_cur) < size) {
        char *chunk = malloc(POOL_CHUNK);
        if (!chunk) return NULL;
        *(void **)chunk = plugin->pool_chunks;   /* the rest of the old chunk (under POOL_MAX bytes) is not used again */
        plugin->pool_chunks = chunk;
        plugin->pool_cur = chunk + POOL_HEADER;
        plugin->pool_end = chunk + POOL_CHUNK;
    }
    void *block = plugin->pool_cur;
    plugin->pool_cur += size;
    return block;
}

static void pool_put(PluginRuntime *plugin, void *block, size_t cls) {
    *(void **)block = plugin->pool_free[cls];
    plugin->pool_free[cls] = block;
}

/* Same limit and the same counting of bytes as limited_alloc; only where the memory comes from differs. Lua passes the exact size
 * of the block it frees or resizes, so the size class of a block is known without a header. */
static void *pooled_alloc(void *ud, void *ptr, size_t osize, size_t nsize) {
    PluginRuntime *plugin = ud;
    if (nsize == 0) {
        if (ptr) {
            plugin->used -= osize;
            if (osize <= POOL_MAX) pool_put(plugin, ptr, POOL_CLASS(osize));
            else free(ptr);
        }
        return NULL;
    }
    size_t old = ptr ? osize : 0;
    if (plugin->used - old + nsize > plugin->limit) return NULL;
    void *block;
    if (!ptr) {
        block = nsize <= POOL_MAX ? pool_take(plugin, POOL_CLASS(nsize)) : malloc(nsize);
    } else if (osize > POOL_MAX && nsize > POOL_MAX) {
        block = realloc(ptr, nsize);
    } else if (osize <= POOL_MAX && nsize <= POOL_MAX && POOL_CLASS(osize) == POOL_CLASS(nsize)) {
        block = ptr;   /* the same size class: the block already has the room */
    } else {
        block = nsize <= POOL_MAX ? pool_take(plugin, POOL_CLASS(nsize)) : malloc(nsize);
        if (block) {
            memcpy(block, ptr, osize < nsize ? osize : nsize);
            if (osize <= POOL_MAX) pool_put(plugin, ptr, POOL_CLASS(osize));
            else free(ptr);
        }
    }
    if (block) plugin->used = plugin->used - old + nsize;
    return block;
}

static void pool_release(PluginRuntime *plugin) {
    void *chunk = plugin->pool_chunks;
    while (chunk) {
        void *next = *(void **)chunk;
        free(chunk);
        chunk = next;
    }
    plugin->pool_chunks = NULL;
    plugin->pool_cur = plugin->pool_end = NULL;
    memset(plugin->pool_free, 0, sizeof(plugin->pool_free));
}

static void deadline_hook(lua_State *L, lua_Debug *ar) {
    (void)ar;
    PluginRuntime *plugin = NULL;
    lua_getallocf(L, (void **)&plugin);
    if (!plugin->interrupted && monotonic_ms() >= plugin->deadline) {
        plugin->interrupted = 1;
        lua_sethook(L, deadline_hook, LUA_MASKCOUNT, 1);
    }
    if (plugin->interrupted) luaL_error(L, "script ran too long and was stopped");
}

/* 12.1.0 alpha 29: the same test for the check that the VM runs itself (lua_kbsetdeadline). Non-zero = stop the script. */
static int deadline_cb(lua_State *L) {
    PluginRuntime *plugin = NULL;
    lua_getallocf(L, (void **)&plugin);
    if (!plugin->interrupted && monotonic_ms() >= plugin->deadline) plugin->interrupted = 1;
    return plugin->interrupted;
}

/* Back to normal checking (every DEADLINE_EVERY calls and jumps back, or every HOOK_COUNT instructions with the old hook). */
static void deadline_normal(PluginRuntime *plugin) {
    if (plugin->fast_deadline) lua_kbsetdeadline(plugin->L, deadline_cb, DEADLINE_EVERY);
    else lua_sethook(plugin->L, deadline_hook, LUA_MASKCOUNT, HOOK_COUNT);
}

static PluginRuntime *plugin_of(lua_State *L) {
    PluginRuntime *plugin = NULL;
    lua_getallocf(L, (void **)&plugin);
    return plugin;
}

static void stop_everything(PluginRuntime *plugin) {
    plugin->interrupted = 1;
    if (plugin->fast_deadline) lua_kbcheckdeadline(plugin->L);   /* the next call or jump back raises the error */
    else lua_sethook(plugin->L, deadline_hook, LUA_MASKCOUNT, 1);
}

/* 12.1.0 beta 18: the count hook of the Lua profiler (only set while the profiler is on, and only when the VM checks the deadline itself). */
static void prof_hook(lua_State *L, lua_Debug *ar) {
    PluginRuntime *plugin = NULL;
    lua_getallocf(L, (void **)&plugin);
    if (plugin && plugin->prof) luaprof_sample(plugin->prof, L, ar);
}

/* ------------------------------------------------------------------ text: Java UTF-16 <-> Lua UTF-8 */

/* out needs room for 3 bytes per UTF-16 unit. A lone surrogate becomes U+FFFD. */
static size_t utf16_to_utf8(const jchar *s, jsize n, char *out) {
    char *p = out;
    for (jsize i = 0; i < n; i++) {
        uint32_t c = s[i];
        if (c < 0x80) {
            *p++ = (char)c;
        } else if (c < 0x800) {
            *p++ = (char)(0xC0 | (c >> 6));
            *p++ = (char)(0x80 | (c & 0x3F));
        } else {
            if (c >= 0xD800 && c <= 0xDBFF && i + 1 < n && s[i + 1] >= 0xDC00 && s[i + 1] <= 0xDFFF) {
                c = 0x10000 + ((c - 0xD800) << 10) + (uint32_t)(s[i + 1] - 0xDC00);
                i++;
                *p++ = (char)(0xF0 | (c >> 18));
                *p++ = (char)(0x80 | ((c >> 12) & 0x3F));
                *p++ = (char)(0x80 | ((c >> 6) & 0x3F));
                *p++ = (char)(0x80 | (c & 0x3F));
                continue;
            }
            if (c >= 0xD800 && c <= 0xDFFF) c = 0xFFFD;
            *p++ = (char)(0xE0 | (c >> 12));
            *p++ = (char)(0x80 | ((c >> 6) & 0x3F));
            *p++ = (char)(0x80 | (c & 0x3F));
        }
    }
    return (size_t)(p - out);
}

/* out needs room for one UTF-16 unit per input byte. Malformed bytes become U+FFFD, one per byte. */
static jsize utf8_to_utf16(const unsigned char *s, size_t n, jchar *out) {
    jchar *p = out;
    size_t i = 0;
    while (i < n) {
        uint32_t c = s[i];
        if (c < 0x80) {
            *p++ = (jchar)c;
            i++;
            continue;
        }
        size_t need;
        uint32_t cp;
        if (c >= 0xC2 && c <= 0xDF) { need = 1; cp = c & 0x1F; }
        else if (c >= 0xE0 && c <= 0xEF) { need = 2; cp = c & 0x0F; }
        else if (c >= 0xF0 && c <= 0xF4) { need = 3; cp = c & 0x07; }
        else { *p++ = 0xFFFD; i++; continue; }
        int valid = i + need < n;
        for (size_t k = 1; valid && k <= need; k++) {
            if ((s[i + k] & 0xC0) != 0x80) valid = 0;
            else cp = (cp << 6) | (s[i + k] & 0x3F);
        }
        if (valid && need == 2 && (cp < 0x800 || (cp >= 0xD800 && cp <= 0xDFFF))) valid = 0;
        if (valid && need == 3 && (cp < 0x10000 || cp > 0x10FFFF)) valid = 0;
        if (!valid) { *p++ = 0xFFFD; i++; continue; }
        if (cp >= 0x10000) {
            cp -= 0x10000;
            *p++ = (jchar)(0xD800 + (cp >> 10));
            *p++ = (jchar)(0xDC00 + (cp & 0x3FF));
        } else {
            *p++ = (jchar)cp;
        }
        i += need + 1;
    }
    return (jsize)(p - out);
}

static jstring make_jstring(JNIEnv *env, const char *s, size_t len) {
    jchar stack[256];
    jchar *buf = stack;
    if (len > 256) {
        buf = malloc(len * sizeof(jchar));
        if (!buf) return NULL;
    }
    jsize n = utf8_to_utf16((const unsigned char *)s, len, buf);
    jstring result = (*env)->NewString(env, buf, n);
    if (buf != stack) free(buf);
    return result;
}

/* Pushes the Java string as a Lua string. The buffer is reserved BEFORE the characters are borrowed, so a Lua
 * memory error cannot happen while the JVM still holds them. */
static void push_jstring(lua_State *L, JNIEnv *env, jstring str) {
    if (!str) {
        lua_pushliteral(L, "");
        return;
    }
    jsize n = (*env)->GetStringLength(env, str);
    if (n == 0) {
        lua_pushliteral(L, "");
        return;
    }
    luaL_Buffer b;
    char *dest = luaL_buffinitsize(L, &b, (size_t)n * 3);
    const jchar *chars = (*env)->GetStringChars(env, str, NULL);
    if (!chars) {
        luaL_pushresultsize(&b, 0);   /* the Java exception stays pending; the caller's check catches it */
        return;
    }
    size_t length = utf16_to_utf8(chars, n, dest);
    (*env)->ReleaseStringChars(env, str, chars);
    luaL_pushresultsize(&b, length);
}

/* ------------------------------------------------------------------ Lua -> Java */

typedef struct {
    PluginRuntime *plugin;
    size_t budget;     /* string bytes still allowed */
    unsigned nodes;
    int failed;
    int too_big;
    int timeout;
} Convert;

static jobject java_from_lua(lua_State *L, JNIEnv *env, int idx, int depth, Convert *ctx);

/* A copy of the value's text on top of the stack, without calling metamethods. */
static void push_plain_text(lua_State *L, int idx) {
    switch (lua_type(L, idx)) {
        case LUA_TSTRING:
            lua_pushvalue(L, idx);
            break;
        case LUA_TNUMBER:
            lua_pushvalue(L, idx);
            lua_tolstring(L, -1, NULL);   /* converts the copy in place */
            break;
        case LUA_TBOOLEAN:
            lua_pushstring(L, lua_toboolean(L, idx) ? "true" : "false");
            break;
        case LUA_TNIL:
            lua_pushliteral(L, "nil");
            break;
        default:
            lua_pushfstring(L, "%s: %p", luaL_typename(L, idx), lua_topointer(L, idx));
    }
}

static jstring jstring_from_lua(JNIEnv *env, const char *text, size_t len, Convert *ctx) {
    if (len > ctx->budget) {
        ctx->failed = ctx->too_big = 1;
        return NULL;
    }
    ctx->budget -= len;
    jstring result = make_jstring(env, text, len);
    if (!result) ctx->failed = 1;
    return result;
}

static jobject function_to_java(lua_State *L, JNIEnv *env, int idx, Convert *ctx) {
    PluginRuntime *plugin = ctx->plugin;
    if (plugin->next_callback >= 2147483647) {
        lua_pushliteral(L, "Too many Lua callbacks");
        lua_error(L);
    }
    lua_Integer id = ++plugin->next_callback;
    lua_rawgeti(L, LUA_REGISTRYINDEX, plugin->callbacks);
    lua_pushvalue(L, idx);
    lua_rawseti(L, -2, id);
    lua_pop(L, 1);
    jobject ref = (*env)->NewObject(env, J.fn_ref, J.fn_ref_init, (jint)id);
    if (!ref) ctx->failed = 1;
    return ref;
}

#define PACK_MIN 8        /* shorter lists stay plain objects: the saving is too small to matter */
#define PACK_CHUNK 256

/*
 * A list of numbers as one double[] instead of one boxed Double per element (one JNI call and one allocation each).
 * Returns NULL, with ctx->failed clear, when some element is not a number: the caller then builds the plain list.
 * The value, node and deadline limits count the elements exactly as the plain path does.
 */
static jobject numbers_to_java(lua_State *L, JNIEnv *env, int idx, lua_Integer count, Convert *ctx) {
    for (lua_Integer i = 1; i <= count; i++) {
        lua_rawgeti(L, idx, i);
        int is_number = lua_type(L, -1) == LUA_TNUMBER;
        lua_pop(L, 1);
        if (!is_number) return NULL;
    }
    if ((lua_Unsigned)ctx->nodes + (lua_Unsigned)count > DATA_NODES) {
        ctx->failed = ctx->too_big = 1;
        return NULL;
    }
    ctx->nodes += (unsigned)count;
    if (monotonic_ms() >= ctx->plugin->deadline) {
        ctx->failed = ctx->timeout = 1;
        return NULL;
    }
    jdoubleArray array = (*env)->NewDoubleArray(env, (jsize)count);
    if (!array) {
        ctx->failed = 1;
        return NULL;
    }
    double chunk[PACK_CHUNK];
    for (lua_Integer base = 0; base < count; base += PACK_CHUNK) {
        jsize n = (jsize)((count - base) < PACK_CHUNK ? (count - base) : PACK_CHUNK);
        for (jsize k = 0; k < n; k++) {
            lua_rawgeti(L, idx, base + k + 1);
            chunk[k] = lua_isinteger(L, -1) ? (double)lua_tointeger(L, -1) : (double)lua_tonumber(L, -1);
            lua_pop(L, 1);
        }
        (*env)->SetDoubleArrayRegion(env, array, (jsize)base, n, chunk);
    }
    return array;
}

static jobject table_to_java(lua_State *L, JNIEnv *env, int idx, int depth, Convert *ctx) {
    if (!lua_checkstack(L, 8)) return NULL;
    int top = lua_gettop(L);
    lua_Integer count = 0;
    int integer_keys = 1;
    lua_pushnil(L);
    while (lua_next(L, idx)) {
        count++;
        if (integer_keys && !(lua_type(L, -2) == LUA_TNUMBER && lua_isinteger(L, -2) && lua_tointeger(L, -2) >= 1)) {
            integer_keys = 0;
        }
        lua_pop(L, 1);
    }
    if (count > 100000000) {
        ctx->failed = ctx->too_big = 1;
        return NULL;
    }

    if (integer_keys && (lua_Unsigned)count == lua_rawlen(L, idx)) {
        if (ctx->plugin->packed && count >= PACK_MIN) {
            jobject numbers = numbers_to_java(L, env, idx, count, ctx);
            if (numbers || ctx->failed) return numbers;
        }
        jobjectArray list = (*env)->NewObjectArray(env, (jsize)count, J.object, NULL);
        if (!list) {
            ctx->failed = 1;
            return NULL;
        }
        for (lua_Integer i = 1; i <= count; i++) {
            lua_rawgeti(L, idx, i);
            jobject item = java_from_lua(L, env, -1, depth + 1, ctx);
            lua_pop(L, 1);
            if (item) {
                (*env)->SetObjectArrayElement(env, list, (jsize)(i - 1), item);
                (*env)->DeleteLocalRef(env, item);
            }
            if (ctx->failed || (*env)->ExceptionCheck(env)) {
                ctx->failed = 1;
                (*env)->DeleteLocalRef(env, list);
                return NULL;
            }
        }
        return list;
    }

    jobjectArray flat = (*env)->NewObjectArray(env, (jsize)(count * 2), J.object, NULL);
    if (!flat) {
        ctx->failed = 1;
        return NULL;
    }
    jsize pos = 0;
    lua_pushnil(L);
    while (lua_next(L, idx)) {
        size_t len;
        const char *text;
        int copy = 0;
        if (lua_type(L, -2) == LUA_TSTRING) {
            text = lua_tolstring(L, -2, &len);
        } else {
            push_plain_text(L, -2);   /* never convert the key lua_next is walking */
            text = lua_tolstring(L, -1, &len);
            copy = 1;
        }
        jstring key = jstring_from_lua(env, text, len, ctx);
        if (copy) lua_pop(L, 1);
        jobject value = key ? java_from_lua(L, env, -1, depth + 1, ctx) : NULL;
        if (key && !ctx->failed) {
            (*env)->SetObjectArrayElement(env, flat, pos, key);
            if (value) (*env)->SetObjectArrayElement(env, flat, pos + 1, value);
            pos += 2;
        }
        if (key) (*env)->DeleteLocalRef(env, key);
        if (value) (*env)->DeleteLocalRef(env, value);
        if (ctx->failed || (*env)->ExceptionCheck(env)) {
            ctx->failed = 1;
            lua_settop(L, top);
            (*env)->DeleteLocalRef(env, flat);
            return NULL;
        }
        lua_pop(L, 1);   /* the value; the key stays for lua_next */
    }
    jobject map = (*env)->NewObject(env, J.map, J.map_init, flat);
    (*env)->DeleteLocalRef(env, flat);
    if (!map) ctx->failed = 1;
    return map;
}

/* Returns a new local reference, or NULL for nil (and for failure, with ctx->failed set). */
static jobject java_from_lua(lua_State *L, JNIEnv *env, int idx, int depth, Convert *ctx) {
    idx = lua_absindex(L, idx);
    if (ctx->failed || depth > MAX_DEPTH) return NULL;
    if (++ctx->nodes > DATA_NODES) {   /* the old JSON bridge stopped these at 16 MiB of text */
        ctx->failed = ctx->too_big = 1;
        return NULL;
    }
    if ((ctx->nodes & 255u) == 0 && monotonic_ms() >= ctx->plugin->deadline) {
        ctx->failed = ctx->timeout = 1;
        return NULL;
    }
    switch (lua_type(L, idx)) {
        case LUA_TNIL:
            return NULL;
        case LUA_TBOOLEAN:
            return (*env)->NewLocalRef(env, lua_toboolean(L, idx) ? J.bool_true : J.bool_false);
        case LUA_TNUMBER: {
            double d = lua_isinteger(L, idx) ? (double)lua_tointeger(L, idx) : (double)lua_tonumber(L, idx);
            jobject boxed = (*env)->CallStaticObjectMethod(env, J.double_, J.double_value_of, (jdouble)d);
            if (!boxed || (*env)->ExceptionCheck(env)) ctx->failed = 1;
            return boxed;
        }
        case LUA_TSTRING: {
            size_t len;
            const char *text = lua_tolstring(L, idx, &len);
            return jstring_from_lua(env, text, len, ctx);
        }
        case LUA_TFUNCTION:
            return function_to_java(L, env, idx, ctx);
        case LUA_TTABLE:
            return table_to_java(L, env, idx, depth, ctx);
        default: {   /* userdata, threads: the text tostring would give */
            size_t len;
            push_plain_text(L, idx);
            const char *text = lua_tolstring(L, -1, &len);
            jstring result = jstring_from_lua(env, text, len, ctx);
            lua_pop(L, 1);
            return result;
        }
    }
}

/* ------------------------------------------------------------------ Lua -> Java, flat (12.1.0 alpha 7)
 *
 * The object path above makes one JNI call per value: a boxed Double per number, a String per key, an Object[] and a LuaMap
 * per table. A scene update with a few hundred objects is thousands of JNI calls, each one slow on a phone. This path
 * writes the whole argument list into three arrays in C and hands them over in ONE call:
 *   bytes   a tag per value, plus counts and string lengths as varints
 *   nums    every number, as a double, in reading order
 *   chars   every string, as UTF-16 (the same conversion as the object path), in reading order
 * Tags: NIL, FALSE, TRUE, NUM (next double), STR len, LIST n items, MAP n (key len, value) pairs, NUMS n (the next n
 * doubles, a packed list), FN id. LuaPluginRuntime.kt reads them back into the same objects the object path produces.
 * The limits (16 MiB of text, 6 million values, depth, deadline) are counted exactly as on the object path.
 */
enum { W_NIL, W_FALSE, W_TRUE, W_NUM, W_STR, W_LIST, W_MAP, W_NUMS, W_FN };

#define WIRE_KEEP_BYTES (1u << 20)      /* buffers that grew past this are freed after the call */
#define WIRE_KEEP_NUMS (1u << 17)
#define WIRE_KEEP_CHARS (1u << 19)

static int grow_buffer(void **buffer, size_t *cap, size_t used, size_t extra, size_t unit) {
    size_t need = used + extra;
    if (need <= *cap) return 1;
    size_t next = *cap ? *cap : 1024;
    while (next < need) next *= 2;
    void *block = realloc(*buffer, next * unit);
    if (!block) return 0;
    *buffer = block;
    *cap = next;
    return 1;
}

static void wput_byte(Convert *ctx, unsigned char b) {
    PluginRuntime *p = ctx->plugin;
    if (p->wlen == p->wcap && !grow_buffer((void **)&p->wbuf, &p->wcap, p->wlen, 1, 1)) {
        ctx->failed = 1;
        return;
    }
    p->wbuf[p->wlen++] = b;
}

static void wput_varint(Convert *ctx, size_t v) {
    while (v >= 0x80) {
        wput_byte(ctx, (unsigned char)((v & 0x7F) | 0x80));
        v >>= 7;
    }
    wput_byte(ctx, (unsigned char)v);
}

static void wput_number(Convert *ctx, double d) {
    PluginRuntime *p = ctx->plugin;
    if (p->nlen == p->ncap && !grow_buffer((void **)&p->wnum, &p->ncap, p->nlen, 1, sizeof(double))) {
        ctx->failed = 1;
        return;
    }
    p->wnum[p->nlen++] = d;
}

/* the text as UTF-16 in chars and its length in units in bytes (the caller writes the tag first) */
static void wput_text(Convert *ctx, const char *text, size_t len) {
    PluginRuntime *p = ctx->plugin;
    if (len > ctx->budget) {
        ctx->failed = ctx->too_big = 1;
        return;
    }
    ctx->budget -= len;
    if (!grow_buffer((void **)&p->wchr, &p->ccap, p->clen, len, sizeof(jchar))) {
        ctx->failed = 1;
        return;
    }
    jsize units = len ? utf8_to_utf16((const unsigned char *)text, len, p->wchr + p->clen) : 0;
    p->clen += (size_t)units;
    wput_varint(ctx, (size_t)units);
}

static void wire_encode(lua_State *L, int idx, int depth, Convert *ctx);

static void wire_numbers(lua_State *L, int idx, lua_Integer count, Convert *ctx) {
    PluginRuntime *p = ctx->plugin;
    if (!grow_buffer((void **)&p->wnum, &p->ncap, p->nlen, (size_t)count, sizeof(double))) {
        ctx->failed = 1;
        return;
    }
    for (lua_Integer i = 1; i <= count; i++) {
        lua_rawgeti(L, idx, i);
        p->wnum[p->nlen++] = lua_isinteger(L, -1) ? (double)lua_tointeger(L, -1) : (double)lua_tonumber(L, -1);
        lua_pop(L, 1);
    }
}

static void table_to_wire(lua_State *L, int idx, int depth, Convert *ctx) {
    if (!lua_checkstack(L, 8)) {
        wput_byte(ctx, W_NIL);
        return;
    }
    int top = lua_gettop(L);
    lua_Integer count = 0;
    int integer_keys = 1;
    lua_pushnil(L);
    while (lua_next(L, idx)) {
        count++;
        if (integer_keys && !(lua_type(L, -2) == LUA_TNUMBER && lua_isinteger(L, -2) && lua_tointeger(L, -2) >= 1)) {
            integer_keys = 0;
        }
        lua_pop(L, 1);
    }
    if (count > 100000000) {
        ctx->failed = ctx->too_big = 1;
        return;
    }

    if (integer_keys && (lua_Unsigned)count == lua_rawlen(L, idx)) {
        if (ctx->plugin->packed && count >= PACK_MIN) {
            int all_numbers = 1;
            for (lua_Integer i = 1; i <= count && all_numbers; i++) {
                lua_rawgeti(L, idx, i);
                all_numbers = lua_type(L, -1) == LUA_TNUMBER;
                lua_pop(L, 1);
            }
            if (all_numbers) {
                if ((lua_Unsigned)ctx->nodes + (lua_Unsigned)count > DATA_NODES) {
                    ctx->failed = ctx->too_big = 1;
                    return;
                }
                ctx->nodes += (unsigned)count;
                if (monotonic_ms() >= ctx->plugin->deadline) {
                    ctx->failed = ctx->timeout = 1;
                    return;
                }
                wput_byte(ctx, W_NUMS);
                wput_varint(ctx, (size_t)count);
                wire_numbers(L, idx, count, ctx);
                return;
            }
        }
        wput_byte(ctx, W_LIST);
        wput_varint(ctx, (size_t)count);
        for (lua_Integer i = 1; i <= count; i++) {
            lua_rawgeti(L, idx, i);
            wire_encode(L, -1, depth + 1, ctx);
            lua_pop(L, 1);
            if (ctx->failed) return;
        }
        return;
    }

    wput_byte(ctx, W_MAP);
    wput_varint(ctx, (size_t)count);
    lua_pushnil(L);
    while (lua_next(L, idx)) {
        size_t len;
        const char *text;
        int copy = 0;
        if (lua_type(L, -2) == LUA_TSTRING) {
            text = lua_tolstring(L, -2, &len);
        } else {
            push_plain_text(L, -2);   /* never convert the key lua_next is walking */
            text = lua_tolstring(L, -1, &len);
            copy = 1;
        }
        wput_text(ctx, text, len);
        if (copy) lua_pop(L, 1);
        if (!ctx->failed) wire_encode(L, -1, depth + 1, ctx);
        if (ctx->failed) {
            lua_settop(L, top);
            return;
        }
        lua_pop(L, 1);   /* the value; the key stays for lua_next */
    }
}

static void wire_encode(lua_State *L, int idx, int depth, Convert *ctx) {
    idx = lua_absindex(L, idx);
    if (ctx->failed) return;
    if (depth > MAX_DEPTH) {
        wput_byte(ctx, W_NIL);
        return;
    }
    if (++ctx->nodes > DATA_NODES) {
        ctx->failed = ctx->too_big = 1;
        return;
    }
    if ((ctx->nodes & 255u) == 0 && monotonic_ms() >= ctx->plugin->deadline) {
        ctx->failed = ctx->timeout = 1;
        return;
    }
    switch (lua_type(L, idx)) {
        case LUA_TNIL:
            wput_byte(ctx, W_NIL);
            break;
        case LUA_TBOOLEAN:
            wput_byte(ctx, lua_toboolean(L, idx) ? W_TRUE : W_FALSE);
            break;
        case LUA_TNUMBER:
            wput_byte(ctx, W_NUM);
            wput_number(ctx, lua_isinteger(L, idx) ? (double)lua_tointeger(L, idx) : (double)lua_tonumber(L, idx));
            break;
        case LUA_TSTRING: {
            size_t len;
            const char *text = lua_tolstring(L, idx, &len);
            wput_byte(ctx, W_STR);
            wput_text(ctx, text, len);
            break;
        }
        case LUA_TFUNCTION: {
            PluginRuntime *plugin = ctx->plugin;
            if (plugin->next_callback >= 2147483647) {
                lua_pushliteral(L, "Too many Lua callbacks");
                lua_error(L);
            }
            lua_Integer id = ++plugin->next_callback;
            lua_rawgeti(L, LUA_REGISTRYINDEX, plugin->callbacks);
            lua_pushvalue(L, idx);
            lua_rawseti(L, -2, id);
            lua_pop(L, 1);
            wput_byte(ctx, W_FN);
            wput_varint(ctx, (size_t)id);
            break;
        }
        case LUA_TTABLE:
            table_to_wire(L, idx, depth, ctx);
            break;
        default: {   /* userdata, threads: the text tostring would give */
            size_t len;
            push_plain_text(L, idx);
            const char *text = lua_tolstring(L, -1, &len);
            wput_byte(ctx, W_STR);
            wput_text(ctx, text, len);
            lua_pop(L, 1);
        }
    }
}

/* Makes sure the Java array in *array holds at least `need` elements (kind 'B', 'D' or 'C'). */
static int ensure_java_array(JNIEnv *env, jarray *array, jsize *cap, jsize need, char kind) {
    if (*array && *cap >= need) return 1;
    if (*array) {
        (*env)->DeleteGlobalRef(env, *array);
        *array = NULL;
        *cap = 0;
    }
    jsize size = need < 2048 ? 2048 : need;
    jarray local = kind == 'B' ? (jarray)(*env)->NewByteArray(env, size)
                 : kind == 'D' ? (jarray)(*env)->NewDoubleArray(env, size)
                 : (jarray)(*env)->NewCharArray(env, size);
    if (!local) return 0;
    *array = (jarray)(*env)->NewGlobalRef(env, local);
    (*env)->DeleteLocalRef(env, local);
    if (!*array) return 0;
    *cap = size;
    return 1;
}

/* Copies the three arrays to their Java twins. Returns 0 on failure (an exception is pending). */
static int wire_upload(PluginRuntime *p, JNIEnv *env) {
    if (!ensure_java_array(env, (jarray *)&p->jbytes, &p->jbytes_cap, (jsize)(p->wlen ? p->wlen : 1), 'B')) return 0;
    if (!ensure_java_array(env, (jarray *)&p->jnums, &p->jnums_cap, (jsize)(p->nlen ? p->nlen : 1), 'D')) return 0;
    if (!ensure_java_array(env, (jarray *)&p->jchars, &p->jchars_cap, (jsize)(p->clen ? p->clen : 1), 'C')) return 0;
    if (p->wlen) (*env)->SetByteArrayRegion(env, p->jbytes, 0, (jsize)p->wlen, (const jbyte *)p->wbuf);
    if (p->nlen) (*env)->SetDoubleArrayRegion(env, p->jnums, 0, (jsize)p->nlen, p->wnum);
    if (p->clen) (*env)->SetCharArrayRegion(env, p->jchars, 0, (jsize)p->clen, p->wchr);
    return !(*env)->ExceptionCheck(env);
}

/* After a call: a payload that was unusually big does not stay in memory. */
static void wire_trim(PluginRuntime *p, JNIEnv *env) {
    if (p->wcap > WIRE_KEEP_BYTES) { free(p->wbuf); p->wbuf = NULL; p->wcap = 0; }
    if (p->ncap > WIRE_KEEP_NUMS) { free(p->wnum); p->wnum = NULL; p->ncap = 0; }
    if (p->ccap > WIRE_KEEP_CHARS) { free(p->wchr); p->wchr = NULL; p->ccap = 0; }
    if (p->jbytes && p->jbytes_cap > (jsize)WIRE_KEEP_BYTES) { (*env)->DeleteGlobalRef(env, p->jbytes); p->jbytes = NULL; p->jbytes_cap = 0; }
    if (p->jnums && p->jnums_cap > (jsize)WIRE_KEEP_NUMS) { (*env)->DeleteGlobalRef(env, p->jnums); p->jnums = NULL; p->jnums_cap = 0; }
    if (p->jchars && p->jchars_cap > (jsize)WIRE_KEEP_CHARS) { (*env)->DeleteGlobalRef(env, p->jchars); p->jchars = NULL; p->jchars_cap = 0; }
}

/* ------------------------------------------------------------------ Java -> Lua */

static void push_java(lua_State *L, JNIEnv *env, jobject obj, int depth);

static void push_number(lua_State *L, double d) {
    /* whole values become Lua integers, so 5 prints as 5 and not 5.0 (NaN fails both comparisons) */
    if (d >= -9223372036854775808.0 && d < 9223372036854775808.0 && d == floor(d)) {
        lua_pushinteger(L, (lua_Integer)d);
    } else {
        lua_pushnumber(L, (lua_Number)d);
    }
}

static int host_function(lua_State *L);

static void push_java(lua_State *L, JNIEnv *env, jobject obj, int depth) {
    if (!obj || depth > MAX_JAVA_DEPTH || !lua_checkstack(L, 8)) {
        lua_pushnil(L);
        return;
    }
    if ((*env)->IsInstanceOf(env, obj, J.string)) {
        push_jstring(L, env, (jstring)obj);
    } else if ((*env)->IsInstanceOf(env, obj, J.number)) {
        double d = (double)(*env)->CallDoubleMethod(env, obj, J.number_double_value);
        if ((*env)->ExceptionCheck(env)) lua_pushnil(L);
        else push_number(L, d);
    } else if ((*env)->IsInstanceOf(env, obj, J.boolean_)) {
        int b = (*env)->CallBooleanMethod(env, obj, J.boolean_value) ? 1 : 0;
        if ((*env)->ExceptionCheck(env)) lua_pushnil(L);
        else lua_pushboolean(L, b);
    } else if ((*env)->IsInstanceOf(env, obj, J.object_array)) {
        jobjectArray list = (jobjectArray)obj;
        jsize n = (*env)->GetArrayLength(env, list);
        lua_createtable(L, n, 0);
        for (jsize i = 0; i < n; i++) {
            jobject item = (*env)->GetObjectArrayElement(env, list, i);
            push_java(L, env, item, depth + 1);
            if (item) (*env)->DeleteLocalRef(env, item);
            lua_rawseti(L, -2, (lua_Integer)i + 1);   /* a nil leaves a hole, as before */
        }
    } else if ((*env)->IsInstanceOf(env, obj, J.double_array)) {
        jdoubleArray numbers = (jdoubleArray)obj;
        jsize n = (*env)->GetArrayLength(env, numbers);
        lua_createtable(L, n, 0);
        double chunk[PACK_CHUNK];
        for (jsize base = 0; base < n; base += PACK_CHUNK) {
            jsize k = (n - base) < PACK_CHUNK ? (n - base) : PACK_CHUNK;
            (*env)->GetDoubleArrayRegion(env, numbers, base, k, chunk);
            for (jsize j = 0; j < k; j++) {
                push_number(L, chunk[j]);
                lua_rawseti(L, -2, (lua_Integer)(base + j) + 1);
            }
        }
    } else if ((*env)->IsInstanceOf(env, obj, J.map)) {
        jobjectArray flat = (jobjectArray)(*env)->GetObjectField(env, obj, J.map_flat);
        jsize n = flat ? (*env)->GetArrayLength(env, flat) : 0;
        lua_createtable(L, 0, n / 2);
        for (jsize i = 0; i + 1 < n; i += 2) {
            jobject key = (*env)->GetObjectArrayElement(env, flat, i);
            jobject value = (*env)->GetObjectArrayElement(env, flat, i + 1);
            push_jstring(L, env, (jstring)key);
            push_java(L, env, value, depth + 1);
            if (lua_isnil(L, -1)) lua_pop(L, 2);
            else lua_rawset(L, -3);
            if (key) (*env)->DeleteLocalRef(env, key);
            if (value) (*env)->DeleteLocalRef(env, value);
        }
        if (flat) (*env)->DeleteLocalRef(env, flat);
    } else if ((*env)->IsInstanceOf(env, obj, J.host_ref)) {
        jint id = (*env)->GetIntField(env, obj, J.host_id);
        jstring name = (jstring)(*env)->GetObjectField(env, obj, J.host_name);
        lua_pushinteger(L, id);
        push_jstring(L, env, name);
        if (name) (*env)->DeleteLocalRef(env, name);
        lua_pushcclosure(L, host_function, 2);
    } else if ((*env)->IsInstanceOf(env, obj, J.fn_ref)) {
        jint id = (*env)->GetIntField(env, obj, J.fn_id);
        lua_rawgeti(L, LUA_REGISTRYINDEX, plugin_of(L)->callbacks);
        lua_rawgeti(L, -1, id);   /* nil when the function is gone */
        lua_remove(L, -2);
    } else if ((*env)->IsInstanceOf(env, obj, J.json_text)) {
        jstring text = (jstring)(*env)->GetObjectField(env, obj, J.json_text_field);
        if (plugin_of(L)->native_json) lua_pushcfunction(L, kbh_json_decode);
        else lua_rawgeti(L, LUA_REGISTRYINDEX, plugin_of(L)->bridge_json);
        push_jstring(L, env, text);
        if (text) (*env)->DeleteLocalRef(env, text);
        if (lua_pcall(L, 1, 1, 0) != LUA_OK) {   /* unparsable JSON is nil, as with kb.json.decode */
            lua_pop(L, 1);
            lua_pushnil(L);
        }
    } else {
        lua_pushnil(L);
    }
}

/* ------------------------------------------------------------------ calls from Lua into Kotlin */

/* A Kotlin function seen from Lua: upvalue 1 is its id, upvalue 2 its name. */
static int host_function(lua_State *L) {
    PluginRuntime *plugin = plugin_of(L);
    JNIEnv *env = plugin->env;
    lua_Integer id = lua_tointeger(L, lua_upvalueindex(1));
    int count = lua_gettop(L);
    /* an earlier host call left a Java exception pending (the script was stopped): never touch JNI again */
    if ((*env)->ExceptionCheck(env)) {
        stop_everything(plugin);
        return luaL_error(L, "script ran too long and was stopped");
    }

    Convert ctx = {plugin, DATA_LIMIT, 0, 0, 0, 0};
    int flat = plugin->wire && plugin->dispatch_wire;   /* 12.1.0 alpha 7: see wire_encode */
    jobjectArray args = NULL;
    if (flat) {
        plugin->wlen = plugin->nlen = plugin->clen = 0;
        for (int i = 1; i <= count && !ctx.failed; i++) wire_encode(L, i, 0, &ctx);
        if (!ctx.failed && !wire_upload(plugin, env)) ctx.failed = 1;
    } else {
        args = (*env)->NewObjectArray(env, count, J.object, NULL);
        if (!args) ctx.failed = 1;
        for (int i = 1; i <= count && !ctx.failed; i++) {
            jobject item = java_from_lua(L, env, i, 0, &ctx);
            if (item) {
                (*env)->SetObjectArrayElement(env, args, i - 1, item);
                (*env)->DeleteLocalRef(env, item);
            }
            if ((*env)->ExceptionCheck(env)) ctx.failed = 1;
        }
    }
    if (ctx.failed) {
        if (args) (*env)->DeleteLocalRef(env, args);
        if (flat) wire_trim(plugin, env);
        if ((*env)->ExceptionCheck(env)) {
            stop_everything(plugin);
            return luaL_error(L, "Host call failed");
        }
        if (ctx.timeout) {
            stop_everything(plugin);
            return luaL_error(L, "script ran too long and was stopped");
        }
        if (ctx.too_big) return luaL_error(L, "Plugin data exceeds 16 MiB");
        return luaL_error(L, "not enough memory");
    }

    int64_t started = monotonic_ms();
    jobject result = flat
        ? (*env)->CallObjectMethod(env, plugin->owner, plugin->dispatch_wire, (jint)id, plugin->jbytes, plugin->jnums, plugin->jchars, (jint)count)
        : (*env)->CallObjectMethod(env, plugin->owner, plugin->dispatch_host, (jint)id, args);
    if (args) (*env)->DeleteLocalRef(env, args);
    if (flat) wire_trim(plugin, env);
    /* time spent inside the keyboard is not script time */
    plugin->deadline += monotonic_ms() - started;

    if ((*env)->ExceptionCheck(env)) {
        /* keep the Java exception pending (the Kotlin side rethrows it) and unwind the script */
        if (result) (*env)->DeleteLocalRef(env, result);
        stop_everything(plugin);
        return luaL_error(L, "Host call failed");
    }
    if (result && (*env)->IsInstanceOf(env, result, J.host_error)) {
        jstring message = (jstring)(*env)->GetObjectField(env, result, J.error_message);
        (*env)->DeleteLocalRef(env, result);
        if (message) {
            push_jstring(L, env, message);
            (*env)->DeleteLocalRef(env, message);
        } else {
            lua_pushfstring(L, "host call %s failed", lua_tostring(L, lua_upvalueindex(2)));
        }
        luaL_where(L, 1);   /* the position of the Lua code that made the call */
        lua_insert(L, -2);
        lua_concat(L, 2);
        return lua_error(L);
    }
    push_java(L, env, result, 0);
    if (result) (*env)->DeleteLocalRef(env, result);
    if ((*env)->ExceptionCheck(env)) {
        stop_everything(plugin);
        return luaL_error(L, "Host call failed");
    }
    return 1;
}

/* ------------------------------------------------------------------ calls from Kotlin into Lua */

static int message_handler(lua_State *L) {
    if (!lua_isstring(L, 1)) {
        lua_pushfstring(L, "(error object is a %s value)", luaL_typename(L, 1));
    }
    return 1;
}

typedef struct {
    jint id;
    jobjectArray args;
    jintArray expired;
    jboolean read_result;
    jobject result;      /* out: local reference to the converted result */
    jobject bindings;    /* install only */
} Frame;

/* lua_pcall target: calls Lua callback frame->id with the Java arguments. */
static int call_callback(lua_State *L) {
    Frame *frame = lua_touserdata(L, 1);
    PluginRuntime *plugin = plugin_of(L);
    JNIEnv *env = plugin->env;

    if (frame->expired) {
        jsize n = (*env)->GetArrayLength(env, frame->expired);
        jint *ids = n ? (*env)->GetIntArrayElements(env, frame->expired, NULL) : NULL;
        if (ids) {
            lua_rawgeti(L, LUA_REGISTRYINDEX, plugin->callbacks);
            for (jsize i = 0; i < n; i++) {
                lua_pushnil(L);
                lua_rawseti(L, -2, ids[i]);
            }
            lua_pop(L, 1);
            (*env)->ReleaseIntArrayElements(env, frame->expired, ids, JNI_ABORT);
        }
    }

    lua_rawgeti(L, LUA_REGISTRYINDEX, plugin->callbacks);
    lua_rawgeti(L, -1, frame->id);
    lua_remove(L, -2);
    if (!lua_isfunction(L, -1)) {
        lua_pushliteral(L, "the Lua callback is gone");
        return lua_error(L);
    }
    jsize n = frame->args ? (*env)->GetArrayLength(env, frame->args) : 0;
    luaL_checkstack(L, n + 8, "too many arguments");
    for (jsize i = 0; i < n; i++) {
        jobject item = (*env)->GetObjectArrayElement(env, frame->args, i);
        push_java(L, env, item, 0);
        if (item) (*env)->DeleteLocalRef(env, item);
    }
    if ((*env)->ExceptionCheck(env)) {
        stop_everything(plugin);
        return luaL_error(L, "Host call failed");
    }
    lua_call(L, n, frame->read_result ? 1 : 0);

    if (frame->read_result) {
        Convert ctx = {plugin, DATA_LIMIT, 0, 0, 0, 0};
        frame->result = java_from_lua(L, env, -1, 0, &ctx);
        if (ctx.failed) {
            if ((*env)->ExceptionCheck(env)) {
                stop_everything(plugin);
                return luaL_error(L, "Host call failed");
            }
            if (ctx.timeout) {
                stop_everything(plugin);
                return luaL_error(L, "script ran too long and was stopped");
            }
            if (ctx.too_big) return luaL_error(L, "Plugin data exceeds 16 MiB");
            return luaL_error(L, "not enough memory");
        }
    }
    return 0;
}

/* lua_pcall target: install(bindings) from the bridge. */
static int install_bindings(lua_State *L) {
    Frame *frame = lua_touserdata(L, 1);
    PluginRuntime *plugin = plugin_of(L);
    lua_rawgeti(L, LUA_REGISTRYINDEX, plugin->bridge_install);
    push_java(L, plugin->env, frame->bindings, 0);
    kbh_open(L);                                  /* the native helpers: kb.vec3, kb.quat, kb.mat4, kb.noise and the C JSON parser */
    lua_pushboolean(L, plugin->native_json);
    lua_pushboolean(L, plugin->native_noise);
    lua_call(L, 4, 0);
    return 0;
}

/* lua_pcall target: keeps the functions the bridge chunk returned. */
static int store_bridge(lua_State *L) {
    PluginRuntime *plugin = plugin_of(L);
    luaL_checktype(L, 1, LUA_TTABLE);
    lua_getfield(L, 1, "install");
    plugin->bridge_install = luaL_ref(L, LUA_REGISTRYINDEX);
    lua_getfield(L, 1, "jsonDecode");
    plugin->bridge_json = luaL_ref(L, LUA_REGISTRYINDEX);
    lua_newtable(L);
    plugin->callbacks = luaL_ref(L, LUA_REGISTRYINDEX);
    return 0;
}

static const luaL_Reg safe_libs[] = {
    {LUA_GNAME, luaopen_base},
    {LUA_COLIBNAME, luaopen_coroutine},
    {LUA_TABLIBNAME, luaopen_table},
    {LUA_STRLIBNAME, luaopen_string},
    {LUA_UTF8LIBNAME, luaopen_utf8},
    {LUA_MATHLIBNAME, luaopen_math},
    {NULL, NULL}
};

static void open_safe_libs(lua_State *L) {
    for (const luaL_Reg *lib = safe_libs; lib->func; lib++) {
        luaL_requiref(L, lib->name, lib->func, 1);
        lua_pop(L, 1);
    }
    /* nothing that reads files or runs binary chunks */
    static const char *removed[] = {"dofile", "loadfile", "collectgarbage", NULL};
    for (int i = 0; removed[i]; i++) {
        lua_pushnil(L);
        lua_setglobal(L, removed[i]);
    }
    lua_getglobal(L, "string");
    lua_pushnil(L);
    lua_setfield(L, -2, "dump");
    lua_pop(L, 1);
}

JNIEXPORT jlong JNICALL
Java_com_expressive_keyboard_LuaPluginRuntime_nativeCreate(JNIEnv *env, jobject owner, jint options, jint limitMb) {
    if (!jni_init(env)) return 0;
    jclass cls = (*env)->GetObjectClass(env, owner);
    jmethodID dispatch = (*env)->GetMethodID(env, cls, "dispatchHost", "(I[Ljava/lang/Object;)Ljava/lang/Object;");
    if (!dispatch) return 0;
    jmethodID dispatch_wire = (*env)->GetMethodID(env, cls, "dispatchHostFlat", "(I[B[D[CI)Ljava/lang/Object;");
    if (!dispatch_wire) (*env)->ExceptionClear(env);   /* an older Kotlin side: the object path only */
    PluginRuntime *plugin = calloc(1, sizeof(*plugin));
    if (!plugin) return 0;
    plugin->fast_deadline = (options & OPT_FAST_DEADLINE) ? 1 : 0;
    plugin->pool = (options & OPT_POOL) ? 1 : 0;
    plugin->limit = MEMORY_LIMIT;
    if (limitMb >= 32 && limitMb <= 1024) plugin->limit = (size_t)limitMb * 1024u * 1024u;
    if (sizeof(void *) == 4 && plugin->limit > 128u * 1024u * 1024u) plugin->limit = 128u * 1024u * 1024u;   /* 32-bit: little address space */
    plugin->L = lua_newstate(plugin->pool ? pooled_alloc : limited_alloc, plugin, luaL_makeseed(NULL));   /* Lua 5.5 takes a seed for string hashes */
    if (!plugin->L) {
        pool_release(plugin);
        free(plugin);
        return 0;
    }
    plugin->dispatch_host = dispatch;
    plugin->dispatch_wire = dispatch_wire;
    plugin->bridge_install = plugin->bridge_json = plugin->callbacks = LUA_NOREF;
    plugin->deadline = INT64_MAX;
    open_safe_libs(plugin->L);
    deadline_normal(plugin);
    return (jlong)(intptr_t)plugin;
}

static jbyteArray response_bytes(JNIEnv *env, int failed, const char *text, size_t length) {
    jbyteArray response = (*env)->NewByteArray(env, (jsize)length + 1);
    if (!response) return NULL;
    jbyte status = (jbyte)failed;
    (*env)->SetByteArrayRegion(env, response, 0, 1, &status);
    if (length) (*env)->SetByteArrayRegion(env, response, 1, (jsize)length, (const jbyte *)text);
    return response;
}

/* Runs a source chunk. On success leaves one value on the stack and returns LUA_OK. */
static int evaluate(PluginRuntime *plugin, JNIEnv *env, jint mode, jbyteArray code, jstring filename) {
    lua_State *L = plugin->L;
    lua_pushcfunction(L, message_handler);
    int handler = lua_gettop(L);

    jsize length = (*env)->GetArrayLength(env, code);
    jbyte *source = (*env)->GetByteArrayElements(env, code, NULL);
    if (!source) {
        lua_pushliteral(L, "not enough memory");
        return LUA_ERRMEM;
    }
    const char *name = (*env)->GetStringUTFChars(env, filename, NULL);
    char chunkname[256];
    chunkname[0] = '=';
    strncpy(chunkname + 1, name ? name : "plugin", sizeof(chunkname) - 2);
    chunkname[sizeof(chunkname) - 1] = '\0';
    if (name) (*env)->ReleaseStringUTFChars(env, filename, name);
    /* text chunks only: precompiled bytecode can crash the VM */
    int status = luaL_loadbufferx(L, (const char *)source, (size_t)length, chunkname, "t");
    if (status == LUA_OK) status = lua_pcall(L, 0, mode == BOOTSTRAP ? 1 : 0, handler);
    if (status == LUA_OK && mode == BOOTSTRAP) {
        lua_pushcfunction(L, store_bridge);
        lua_insert(L, -2);
        status = lua_pcall(L, 1, 0, handler);
    }
    if (status == LUA_OK) lua_pushliteral(L, "");
    (*env)->ReleaseByteArrayElements(env, code, source, JNI_ABORT);
    return status;
}

/* Deadline and nesting bookkeeping shared by every way into the VM. A call can nest: Lua calls a host function,
 * which calls back into a Lua callback. */
typedef struct {
    int nested;
    int64_t previous_deadline;
    int previous_interrupt;
    int top;
} Entry;

static void enter_run(PluginRuntime *plugin, JNIEnv *env, jobject owner, jlong budget, Entry *entry) {
    lua_State *L = plugin->L;
    entry->nested = plugin->depth++;
    entry->previous_deadline = plugin->deadline;
    entry->previous_interrupt = plugin->interrupted;
    entry->top = lua_gettop(L);
    plugin->deadline = monotonic_ms() + budget;
    if (!entry->nested) {
        plugin->env = env;
        plugin->owner = owner;
        plugin->interrupted = 0;
        deadline_normal(plugin);
        luaprof_mark(plugin->prof);   /* the time before this call is not the plugin's */
    } else if (entry->previous_deadline < plugin->deadline) {
        plugin->deadline = entry->previous_deadline;
    }
}

static void leave_run(PluginRuntime *plugin, const Entry *entry) {
    lua_State *L = plugin->L;
    lua_settop(L, entry->top);
    plugin->depth--;
    int was_interrupted = plugin->interrupted;
    plugin->interrupted = entry->previous_interrupt;
    plugin->deadline = entry->previous_deadline;
    if (!entry->nested) {
        plugin->owner = NULL;
        plugin->env = NULL;
        /* leave the hook running every instruction only while a stop is in progress */
        deadline_normal(plugin);
    } else if (was_interrupted && !entry->previous_interrupt) {
        plugin->interrupted = 1;   /* a nested call that timed out stops the outer script too */
    }
}

/* Turns the Lua error message on top of the stack into a pending IllegalStateException. */
static void throw_lua_error(PluginRuntime *plugin, JNIEnv *env) {
    lua_State *L = plugin->L;
    size_t length = 0;
    const char *text = lua_tolstring(L, -1, &length);
    if (!text) {
        text = "Lua execution failed";
        length = strlen(text);
    }
    jstring message = make_jstring(env, text, length);
    if (!message) return;   /* out of memory: that error is already pending */
    jobject error = (*env)->NewObject(env, J.illegal_state, J.illegal_state_init, message);
    if (error) (*env)->Throw(env, (jthrowable)error);
    (*env)->DeleteLocalRef(env, message);
    if (error) (*env)->DeleteLocalRef(env, error);
}

JNIEXPORT jbyteArray JNICALL
Java_com_expressive_keyboard_LuaPluginRuntime_nativeRun(
        JNIEnv *env, jobject owner, jlong handle, jint mode, jbyteArray code, jstring filename, jlong budget) {
    PluginRuntime *plugin = (PluginRuntime *)(intptr_t)handle;
    lua_State *L = plugin->L;
    Entry entry;
    enter_run(plugin, env, owner, budget, &entry);

    int status = evaluate(plugin, env, mode, code, filename);
    int java_failed = (*env)->ExceptionCheck(env);
    jbyteArray response = NULL;

    if (!plugin->interrupted && !java_failed) {
        size_t length = 0;
        const char *text = lua_tolstring(L, -1, &length);   /* the result or the error message */
        if (status == LUA_OK) {
            response = response_bytes(env, 0, "", 0);
        } else {
            const char *message = text ? text : "Lua execution failed";
            response = response_bytes(env, 1, message, text ? length : strlen(message));
        }
    }
    leave_run(plugin, &entry);
    return response;
}

/* Hands the host bindings to the bridge, which makes them globals. Returns false when the script was stopped. */
JNIEXPORT jboolean JNICALL
Java_com_expressive_keyboard_LuaPluginRuntime_nativeInstall(
        JNIEnv *env, jobject owner, jlong handle, jobject bindings, jlong budget) {
    PluginRuntime *plugin = (PluginRuntime *)(intptr_t)handle;
    lua_State *L = plugin->L;
    Entry entry;
    enter_run(plugin, env, owner, budget, &entry);

    Frame frame;
    memset(&frame, 0, sizeof(frame));
    frame.bindings = bindings;
    lua_pushcfunction(L, message_handler);
    int handler = lua_gettop(L);
    lua_pushcfunction(L, install_bindings);
    lua_pushlightuserdata(L, &frame);
    int status = lua_pcall(L, 1, 0, handler);

    jboolean ok = JNI_FALSE;
    if (!plugin->interrupted && !(*env)->ExceptionCheck(env)) {
        if (status == LUA_OK) ok = JNI_TRUE;
        else throw_lua_error(plugin, env);
    }
    leave_run(plugin, &entry);
    return ok;
}

/* Calls a Lua callback. Returns a one-element array holding the result (null when it was not asked for or is nil),
 * or null when the script was stopped. A Lua error becomes an IllegalStateException. */
JNIEXPORT jobjectArray JNICALL
Java_com_expressive_keyboard_LuaPluginRuntime_nativeCall(
        JNIEnv *env, jobject owner, jlong handle, jint id, jobjectArray args, jintArray expired,
        jboolean read_result, jlong budget) {
    PluginRuntime *plugin = (PluginRuntime *)(intptr_t)handle;
    lua_State *L = plugin->L;
    Entry entry;
    enter_run(plugin, env, owner, budget, &entry);

    Frame frame;
    memset(&frame, 0, sizeof(frame));
    frame.id = id;
    frame.args = args;
    frame.expired = expired;
    frame.read_result = read_result;
    lua_pushcfunction(L, message_handler);
    int handler = lua_gettop(L);
    lua_pushcfunction(L, call_callback);
    lua_pushlightuserdata(L, &frame);
    int status = lua_pcall(L, 1, 0, handler);

    jobjectArray response = NULL;
    if (!plugin->interrupted && !(*env)->ExceptionCheck(env)) {
        if (status == LUA_OK) {
            response = (*env)->NewObjectArray(env, 1, J.object, NULL);
            if (response && frame.result) (*env)->SetObjectArrayElement(env, response, 0, frame.result);
        } else {
            throw_lua_error(plugin, env);
        }
    }
    if (frame.result) (*env)->DeleteLocalRef(env, frame.result);
    leave_run(plugin, &entry);
    return response;
}

/* The size of the Lua heap of one runtime in KB (for the slow-frame log). */
JNIEXPORT jint JNICALL
Java_com_expressive_keyboard_LuaPluginRuntime_nativeMemoryKb(JNIEnv *env, jobject owner, jlong handle) {
    (void)env;
    (void)owner;
    PluginRuntime *plugin = (PluginRuntime *)(intptr_t)handle;
    return plugin ? (jint)lua_gc(plugin->L, LUA_GCCOUNT) : 0;
}

/*
 * 12.1.0 alpha 28: the time the Lua collector used in this runtime since the last read, as [nanoseconds, steps, longest step in
 * nanoseconds]. "enable" turns the timing of collector steps on or off (two clock reads per step); "reset" starts a new count.
 * For the slow-frame log (Diagnostics), to tell collector pauses from the plugin's own work.
 */
JNIEXPORT jlongArray JNICALL
Java_com_expressive_keyboard_LuaPluginRuntime_nativeGcStats(JNIEnv *env, jobject owner, jlong handle, jboolean enable, jboolean reset) {
    (void)owner;
    PluginRuntime *plugin = (PluginRuntime *)(intptr_t)handle;
    if (!plugin || !plugin->L) return NULL;
    long long out[3];
    lua_kbgcstats(plugin->L, enable ? 1 : 0, reset ? 1 : 0, out);
    jlongArray result = (*env)->NewLongArray(env, 3);
    if (!result) return NULL;
    jlong values[3] = { (jlong)out[0], (jlong)out[1], (jlong)out[2] };
    (*env)->SetLongArrayRegion(env, result, 0, 3, values);
    return result;
}

/*
 * How much the Lua heap may grow before the next collection starts, in percent of the live size. Lua 5.5 starts at 250
 * (5.4 was 200): a mod with 140 MB of live data wants to climb to about 350 MB, and at the 256 MB limit Lua stops everything
 * for one full collection. A lower number keeps the peak near the live size and costs a little more collection work
 * (Diagnostics -> Performance (beta)).
 */
JNIEXPORT void JNICALL
Java_com_expressive_keyboard_LuaPluginRuntime_nativeSetGcPause(JNIEnv *env, jobject owner, jlong handle, jint pause) {
    (void)env;
    (void)owner;
    PluginRuntime *plugin = (PluginRuntime *)(intptr_t)handle;
    if (plugin && plugin->L && pause >= 100 && pause <= 1000) lua_gc(plugin->L, LUA_GCPARAM, LUA_GCPPAUSE, (int)pause);
}

/*
 * 12.1.0 beta 39: the collector mode of one runtime (Diagnostics -> Performance (beta)). Generational: a young collection only walks
 * the objects made since the last one, so a game with a big steady heap does not walk all of it again in every cycle. Returns what
 * lua_gc returns, the mode before the call (LUA_GCINC or LUA_GCGEN), or -1 when Lua refused. Called once, before the plugin's code runs.
 */
JNIEXPORT jint JNICALL
Java_com_expressive_keyboard_LuaPluginRuntime_nativeSetGcMode(JNIEnv *env, jobject owner, jlong handle, jboolean generational) {
    (void)env;
    (void)owner;
    PluginRuntime *plugin = (PluginRuntime *)(intptr_t)handle;
    if (!plugin || !plugin->L) return -1;
    return (jint)lua_gc(plugin->L, generational ? LUA_GCGEN : LUA_GCINC);
}

/* Switches the packed number lists on or off for one runtime (Diagnostics -> Performance). */
JNIEXPORT void JNICALL
Java_com_expressive_keyboard_LuaPluginRuntime_nativeSetPacked(JNIEnv *env, jobject owner, jlong handle, jboolean on) {
    (void)env;
    (void)owner;
    PluginRuntime *plugin = (PluginRuntime *)(intptr_t)handle;
    if (plugin) plugin->packed = on ? 1 : 0;
}

/* Switches the C JSON parser on or off for one runtime (Diagnostics -> Performance). Takes effect for kb.json.decode when the plugin's bindings are installed. */
JNIEXPORT void JNICALL
Java_com_expressive_keyboard_LuaPluginRuntime_nativeSetNativeJson(JNIEnv *env, jobject owner, jlong handle, jboolean on) {
    (void)env;
    (void)owner;
    PluginRuntime *plugin = (PluginRuntime *)(intptr_t)handle;
    if (plugin) plugin->native_json = on ? 1 : 0;
}

/* Switches kb.noise on or off for one runtime (Diagnostics -> Performance, alpha 27). Takes effect when the plugin's bindings are installed. */
JNIEXPORT void JNICALL
Java_com_expressive_keyboard_LuaPluginRuntime_nativeSetNativeNoise(JNIEnv *env, jobject owner, jlong handle, jboolean on) {
    (void)env;
    (void)owner;
    PluginRuntime *plugin = (PluginRuntime *)(intptr_t)handle;
    if (plugin) plugin->native_noise = on ? 1 : 0;
}

/* Switches the flat host-call arguments on or off for one runtime (Diagnostics -> Performance). */
JNIEXPORT void JNICALL
Java_com_expressive_keyboard_LuaPluginRuntime_nativeSetFlat(JNIEnv *env, jobject owner, jlong handle, jboolean on) {
    (void)env;
    (void)owner;
    PluginRuntime *plugin = (PluginRuntime *)(intptr_t)handle;
    if (plugin) plugin->wire = on ? 1 : 0;
}

/*
 * 12.1.0 beta 18: the Lua profiler of one runtime (Diagnostics -> Performance -> "Lua profiler"; see lua_profile.h).
 * op 0: stop and free. op 1: start, or start counting again; does nothing when the VM still uses the old count-hook deadline (that hook is taken).
 * op 2: the slowest functions as ["total_ns<TAB>other_ns<TAB>functions", "ns<TAB>samples<TAB>name<TAB>src:line", ...]; null while it is off.
 */
JNIEXPORT jobjectArray JNICALL
Java_com_expressive_keyboard_LuaPluginRuntime_nativeProfile(JNIEnv *env, jobject owner, jlong handle, jint op, jint top) {
    (void)owner;
    PluginRuntime *plugin = (PluginRuntime *)(intptr_t)handle;
    if (!plugin || !plugin->L) return NULL;
    if (op == 0) {
        if (plugin->prof) {
            lua_sethook(plugin->L, NULL, 0, 0);
            luaprof_free(plugin->prof);
            plugin->prof = NULL;
        }
        return NULL;
    }
    if (op == 1) {
        if (!plugin->fast_deadline) return NULL;
        if (!plugin->prof) plugin->prof = luaprof_new();
        if (!plugin->prof) return NULL;
        luaprof_reset(plugin->prof);
        lua_sethook(plugin->L, prof_hook, LUA_MASKCOUNT, LUAPROF_EVERY);
        return NULL;
    }
    if (op != 2 || !plugin->prof) return NULL;
    if (top < 1) top = 1;
    if (top > 32) top = 32;
    int idx[32];
    int n = luaprof_top(plugin->prof, top, idx);
    jobjectArray result = (*env)->NewObjectArray(env, n + 1, J.string, NULL);
    if (!result) return NULL;
    char buf[200];
    snprintf(buf, sizeof(buf), "%lld\t%lld\t%d", plugin->prof->total_ns, plugin->prof->other_ns, plugin->prof->count);
    for (int i = -1; i < n; i++) {
        if (i >= 0) luaprof_format(plugin->prof, idx[i], buf, sizeof(buf));
        jstring text = (*env)->NewStringUTF(env, buf);
        if (!text) return NULL;
        (*env)->SetObjectArrayElement(env, result, i + 1, text);
        (*env)->DeleteLocalRef(env, text);
    }
    return result;
}

JNIEXPORT void JNICALL
Java_com_expressive_keyboard_LuaPluginRuntime_nativeClose(JNIEnv *env, jobject owner, jlong handle) {
    (void)owner;
    PluginRuntime *plugin = (PluginRuntime *)(intptr_t)handle;
    lua_close(plugin->L);
    luaprof_free(plugin->prof);
    plugin->prof = NULL;
    pool_release(plugin);
    if (plugin->jbytes) (*env)->DeleteGlobalRef(env, plugin->jbytes);
    if (plugin->jnums) (*env)->DeleteGlobalRef(env, plugin->jnums);
    if (plugin->jchars) (*env)->DeleteGlobalRef(env, plugin->jchars);
    free(plugin->wbuf);
    free(plugin->wnum);
    free(plugin->wchr);
    free(plugin);
}
