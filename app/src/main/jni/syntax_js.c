/*
 * 12.1.0 beta 66: a syntax check for the Plugin Studio (QuickJS side). Compiles a script with JS_EVAL_FLAG_COMPILE_ONLY in a
 * runtime of its own, so nothing runs and no plugin state is touched. The same eval type as a plugin run (global).
 */
#ifndef KB_SYNTAX_TEST
#include <jni.h>
#endif
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include "quickjs/quickjs.h"

static void make_ascii(char *s) {
    for (; *s; s++) {
        unsigned char c = (unsigned char)*s;
        if (c == '\n' || c == '\t') continue;
        if (c < 0x20 || c >= 0x7f) *s = '?';
    }
}

/* 0: compiles. 1: syntax error, [out] holds "SyntaxError: text\n    at name:LINE:COL". 2: no memory. */
int kb_js_syntax(const char *code, size_t length, const char *name, char *out, size_t outsize) {
    JSRuntime *rt = JS_NewRuntime();
    if (!rt) { snprintf(out, outsize, "not enough memory"); return 2; }
    JS_SetMemoryLimit(rt, 256 * 1024 * 1024);
    JS_SetMaxStackSize(rt, 256 * 1024);
    JSContext *ctx = JS_NewContext(rt);
    if (!ctx) { JS_FreeRuntime(rt); snprintf(out, outsize, "not enough memory"); return 2; }
    char *source = malloc(length + 1);
    if (!source) { JS_FreeContext(ctx); JS_FreeRuntime(rt); snprintf(out, outsize, "not enough memory"); return 2; }
    memcpy(source, code, length);
    source[length] = '\0';
    JSValue v = JS_Eval(ctx, source, length, name ? name : "script", JS_EVAL_TYPE_GLOBAL | JS_EVAL_FLAG_COMPILE_ONLY);
    free(source);
    int result = 0;
    if (JS_IsException(v)) {
        JSValue ex = JS_GetException(ctx);
        const char *msg = JS_ToCString(ctx, ex);
        size_t n = 0;
        if (msg) n = (size_t)snprintf(out, outsize, "%s", msg);
        JSValue stack = JS_GetPropertyStr(ctx, ex, "stack");
        if (!JS_IsUndefined(stack)) {
            const char *st = JS_ToCString(ctx, stack);
            if (st) { if (n < outsize) snprintf(out + n, outsize - n, "\n%s", st); JS_FreeCString(ctx, st); }
        }
        JS_FreeValue(ctx, stack);
        if (msg) JS_FreeCString(ctx, msg); else snprintf(out, outsize, "syntax error");
        JS_FreeValue(ctx, ex);
        make_ascii(out);
        result = 1;
    }
    JS_FreeValue(ctx, v);
    JS_FreeContext(ctx);
    JS_FreeRuntime(rt);
    return result;
}

#ifndef KB_SYNTAX_TEST
JNIEXPORT jstring JNICALL
Java_com_expressive_keyboard_NativeSyntax_jsCheck0(JNIEnv *env, jclass cls, jbyteArray code, jstring filename) {
    (void)cls;
    jsize length = (*env)->GetArrayLength(env, code);
    jbyte *source = (*env)->GetByteArrayElements(env, code, NULL);
    if (!source) return NULL;
    const char *name = filename ? (*env)->GetStringUTFChars(env, filename, NULL) : NULL;
    char out[2048];
    out[0] = '\0';
    int result = kb_js_syntax((const char *)source, (size_t)length, name, out, sizeof(out));
    if (name) (*env)->ReleaseStringUTFChars(env, filename, name);
    (*env)->ReleaseByteArrayElements(env, code, source, JNI_ABORT);
    if (result == 0) return NULL;
    return (*env)->NewStringUTF(env, out);
}
#endif
