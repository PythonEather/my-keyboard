/*
 * 12.1.0 beta 66: a syntax check for the Plugin Studio. Compiles a Lua script without running it, in a state of its own
 * (no plugin runtime, no host functions), and returns the compiler's message. It uses the same loader and the same text
 * mode as a plugin run (luaL_loadbufferx with "t"), so a script that passes here passes the loading step of a run.
 */
#ifndef KB_SYNTAX_TEST
#include <jni.h>
#endif
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include "lua/lua.h"
#include "lua/lauxlib.h"

/* Messages go back to Java as modified UTF-8: anything that is not plain printable ASCII becomes '?'. */
static void make_ascii(char *s) {
    for (; *s; s++) {
        unsigned char c = (unsigned char)*s;
        if (c == '\n' || c == '\t') continue;
        if (c < 0x20 || c >= 0x7f) *s = '?';
    }
}

/* 0: the script compiles. 1: it does not, [out] holds the message ("name:LINE: text"). 2: no memory. */
int kb_lua_syntax(const char *code, size_t length, const char *name, char *out, size_t outsize) {
    lua_State *L = luaL_newstate();
    if (!L) { snprintf(out, outsize, "not enough memory"); return 2; }
    char chunk[256];
    chunk[0] = '=';
    strncpy(chunk + 1, name ? name : "script", sizeof(chunk) - 2);
    chunk[sizeof(chunk) - 1] = '\0';
    int status = luaL_loadbufferx(L, code, length, chunk, "t");
    int result = 0;
    if (status != LUA_OK) {
        const char *msg = lua_tostring(L, -1);
        snprintf(out, outsize, "%s", msg ? msg : "syntax error");
        make_ascii(out);
        result = status == LUA_ERRMEM ? 2 : 1;
    }
    lua_close(L);
    return result;
}

#ifndef KB_SYNTAX_TEST
JNIEXPORT jstring JNICALL
Java_com_expressive_keyboard_NativeSyntax_luaCheck0(JNIEnv *env, jclass cls, jbyteArray code, jstring filename) {
    (void)cls;
    jsize length = (*env)->GetArrayLength(env, code);
    jbyte *source = (*env)->GetByteArrayElements(env, code, NULL);
    if (!source) return NULL;
    const char *name = filename ? (*env)->GetStringUTFChars(env, filename, NULL) : NULL;
    char out[1024];
    out[0] = '\0';
    int result = kb_lua_syntax((const char *)source, (size_t)length, name, out, sizeof(out));
    if (name) (*env)->ReleaseStringUTFChars(env, filename, name);
    (*env)->ReleaseByteArrayElements(env, code, source, JNI_ABORT);
    if (result == 0) return NULL;
    return (*env)->NewStringUTF(env, out);
}
#endif
