/*
 * 12.1.0 beta 18: a check of app/src/main/jni/lua_profile.h on a PC, with the keyboard's own Lua sources.
 * Build and run (from the repository folder):
 *   gcc -std=gnu99 -O2 -DLUA_USE_POSIX -Iapp/src/main/jni tools/luaprof_test.c app/src/main/jni/lua/*.c -lm -o /tmp/luaprof_test
 * (leave out lua.c and luac.c if the folder has them) and run /tmp/luaprof_test. It prints OK when the profile finds the busy function.
 */
#include "lua/lua.h"
#include "lua/lauxlib.h"
#include "lua/lualib.h"
#include "lua_profile.h"

static LuaProf *prof;

static void hook(lua_State *L, lua_Debug *ar) { luaprof_sample(prof, L, ar); }

static const char *SCRIPT =
    "local function busy(n) local s = 0 for i = 1, n do s = s + math.sin(i) end return s end\n"
    "local function light(n) local s = 0 for i = 1, n do s = s + i end return s end\n"
    "function frame()\n"
    "  busy(300000)\n"
    "  light(30000)\n"
    "end\n";

int main(void) {
    lua_State *L = luaL_newstate();
    luaL_requiref(L, "_G", luaopen_base, 1); lua_pop(L, 1);
    luaL_requiref(L, "math", luaopen_math, 1); lua_pop(L, 1);
    prof = luaprof_new();
    if (!prof) return 2;
    if (luaL_loadbuffer(L, SCRIPT, strlen(SCRIPT), "@main.lua") != 0 || lua_pcall(L, 0, 0, 0) != 0) {
        fprintf(stderr, "load failed: %s\n", lua_tostring(L, -1));
        return 2;
    }
    lua_sethook(L, hook, LUA_MASKCOUNT, LUAPROF_EVERY);
    for (int k = 0; k < 5; k++) {
        luaprof_mark(prof);
        lua_getglobal(L, "frame");
        if (lua_pcall(L, 0, 0, 0) != 0) { fprintf(stderr, "call failed: %s\n", lua_tostring(L, -1)); return 2; }
    }
    lua_sethook(L, NULL, 0, 0);
    int idx[5];
    int n = luaprof_top(prof, 5, idx);
    char line[160];
    printf("total %.1f ms, other %.1f ms, %d functions\n", prof->total_ns / 1e6, prof->other_ns / 1e6, prof->count);
    for (int i = 0; i < n; i++) { luaprof_format(prof, idx[i], line, sizeof(line)); printf("  %s\n", line); }
    if (n < 2) { printf("FAIL: fewer than two functions\n"); return 1; }
    const LuaProfEntry *a = &prof->tab[idx[0]], *b = &prof->tab[idx[1]];
    int ok = a->line == 1 && a->ns > b->ns * 3 && strcmp(a->src, "main.lua") == 0;
    printf(ok ? "OK\n" : "FAIL: busy() should be first by a wide margin\n");
    luaprof_free(prof);
    lua_close(L);
    return ok ? 0 : 1;
}
