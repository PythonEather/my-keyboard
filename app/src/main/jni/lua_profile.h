/*
 * 12.1.0 beta 18: a small sampling profiler for Lua plugins (Diagnostics -> Performance -> "Lua profiler").
 *
 * What it answers: which Lua function was running when the time went. A count hook fires every LUAPROF_EVERY VM instructions. Each time
 * it fires, the time since the previous firing is added to the function that is running now (its "self" time). So:
 *  - time inside a host call (kb.physics.step, kb.overlay) is added to the Lua function that made the call (luaprof_charge);
 *  - the clock is restarted at the start of every call from Java into Lua (luaprof_mark), so the idle time between two frames is never counted;
 *  - code that runs in a coroutine created before the profiler was switched on has no hook, and its time lands on the next function that has one.
 *
 * This file is included by plugin_lua.c after the Lua headers (and by the test in tools/). It needs no other part of the keyboard.
 * The hook itself stays in plugin_lua.c, because only plugin_lua.c knows where the profiler of a runtime is kept.
 */
#ifndef LUA_PROFILE_H
#define LUA_PROFILE_H

#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <time.h>

#define LUAPROF_EVERY 1000      /* VM instructions between two samples */
#define LUAPROF_SLOTS 512       /* hash slots; a power of two is not needed */
#define LUAPROF_LIMIT 440       /* functions kept; more are counted together as "other" */

#define LUAPROF_CALLERS 3       /* 12.2.0 beta 81: callers kept per function */

/* 12.2.0 beta 81: one caller of a function and the self time of the function while that caller had called it. */
typedef struct {
    char src[40];
    char name[28];
    int line;
    int used;
    long long ns;
} LuaProfCaller;

typedef struct {
    char src[40];               /* short_src of the chunk, cut */
    char name[28];              /* the name the first call used, may be empty */
    int line;                   /* line where the function starts */
    int used;
    long long ns;               /* self time */
    long long samples;
    LuaProfCaller callers[LUAPROF_CALLERS];   /* 12.2.0 beta 81: who called it (the callers with the most time; a full list drops the smallest) */
} LuaProfEntry;

typedef struct {
    LuaProfEntry *tab;
    int count;
    long long last;             /* clock at the previous sample or call, 0 = none */
    long long total_ns;
    long long other_ns;         /* time of functions that did not fit, or whose data was missing */
} LuaProf;

static long long luaprof_now(void) {
    struct timespec ts;
    clock_gettime(CLOCK_MONOTONIC, &ts);
    return (long long)ts.tv_sec * 1000000000LL + ts.tv_nsec;
}

static LuaProf *luaprof_new(void) {
    LuaProf *p = (LuaProf *)calloc(1, sizeof(LuaProf));
    if (!p) return NULL;
    p->tab = (LuaProfEntry *)calloc(LUAPROF_SLOTS, sizeof(LuaProfEntry));
    if (!p->tab) {
        free(p);
        return NULL;
    }
    return p;
}

static void luaprof_free(LuaProf *p) {
    if (!p) return;
    free(p->tab);
    free(p);
}

static void luaprof_reset(LuaProf *p) {
    if (!p) return;
    memset(p->tab, 0, LUAPROF_SLOTS * sizeof(LuaProfEntry));
    p->count = 0;
    p->last = 0;
    p->total_ns = 0;
    p->other_ns = 0;
}

/* Called when a call from Java into Lua starts: the time before it (the phone doing something else) is not the plugin's. */
static void luaprof_mark(LuaProf *p) {
    if (p) p->last = luaprof_now();
}

/*
 * 12.2.0 beta 81: notes the function that called the running one (level 1 of the stack), so the report can say not only that a small helper is hot
 * but which loop calls it. Keeps the LUAPROF_CALLERS callers with the most time; when all slots are taken the smallest one is replaced.
 */
static void luaprof_note_caller(LuaProfEntry *e, lua_State *L, int level, long long dt) {
    lua_Debug up;
    const char *src = "[top]";
    const char *name = "";
    int line = 0;
    if (lua_getstack(L, level, &up) && lua_getinfo(L, "Sn", &up)) {
        if (up.what && up.what[0] == 'C') {
            src = "[C]";
        } else {
            src = up.short_src;
            line = up.linedefined;
        }
        if (up.name) name = up.name;
    }
    LuaProfCaller *hit = NULL, *freeSlot = NULL, *weakest = NULL;
    for (int k = 0; k < LUAPROF_CALLERS; k++) {
        LuaProfCaller *c = &e->callers[k];
        if (!c->used) {
            if (!freeSlot) freeSlot = c;
            continue;
        }
        if (c->line == line && strncmp(c->src, src, sizeof(c->src) - 1) == 0) {
            hit = c;
            break;
        }
        if (!weakest || c->ns < weakest->ns) weakest = c;
    }
    if (hit) {
        if (hit->name[0] == 0 && name[0]) strncpy(hit->name, name, sizeof(hit->name) - 1);
        hit->ns += dt;
        return;
    }
    LuaProfCaller *t = freeSlot ? freeSlot : weakest;
    if (!t) return;
    memset(t, 0, sizeof(*t));
    t->used = 1;
    t->line = line;
    strncpy(t->src, src, sizeof(t->src) - 1);
    strncpy(t->name, name, sizeof(t->name) - 1);
    t->ns = dt;
}

/* Adds the time since the previous sample to the function in ar. caller_level is the stack level of that function's caller. */
static void luaprof_add(LuaProf *p, lua_State *L, lua_Debug *ar, int caller_level) {
    if (!p || !p->tab) return;
    long long now = luaprof_now();
    long long dt = p->last ? now - p->last : 0;
    p->last = now;
    if (dt <= 0 || dt > 5000000000LL) return;   /* the first sample after a mark, or a stop of more than 5 s: not counted */
    p->total_ns += dt;
    if (!lua_getinfo(L, "Sn", ar)) {
        p->other_ns += dt;
        return;
    }
    const char *src = ar->short_src;
    int line = ar->linedefined;
    if (ar->what && ar->what[0] == 'C') {
        src = "[C]";
        line = 0;
    }
    const char *name = ar->name ? ar->name : "";
    unsigned h = (unsigned)line * 2654435761u;
    for (const char *c = src; *c; c++) h = h * 31u + (unsigned char)*c;
    unsigned i = h % LUAPROF_SLOTS;
    for (int probe = 0; probe < LUAPROF_SLOTS; probe++, i = (i + 1) % LUAPROF_SLOTS) {
        LuaProfEntry *e = &p->tab[i];
        if (!e->used) {
            if (p->count >= LUAPROF_LIMIT) {
                p->other_ns += dt;
                return;
            }
            e->used = 1;
            e->line = line;
            strncpy(e->src, src, sizeof(e->src) - 1);
            strncpy(e->name, name, sizeof(e->name) - 1);
            e->ns = dt;
            e->samples = 1;
            p->count++;
            luaprof_note_caller(e, L, caller_level, dt);
            return;
        }
        if (e->line == line && strncmp(e->src, src, sizeof(e->src) - 1) == 0) {
            if (e->name[0] == 0 && name[0]) strncpy(e->name, name, sizeof(e->name) - 1);
            e->ns += dt;
            e->samples++;
            luaprof_note_caller(e, L, caller_level, dt);
            return;
        }
    }
    p->other_ns += dt;
}

/* Called by the count hook. ar is the record the hook was given. */
static void luaprof_sample(LuaProf *p, lua_State *L, lua_Debug *ar) {
    luaprof_add(p, L, ar, 1);
}

/* Called from a host function when it starts and again when it returns, so the time spent in the host is added to the Lua function that
 * made the call and not to whichever function the next count hook finds. */
static void luaprof_charge(LuaProf *p, lua_State *L) {
    lua_Debug ar;
    if (p && lua_getstack(L, 1, &ar)) luaprof_add(p, L, &ar, 2);
}

/* The indexes of the (up to) n slowest functions, slowest first. Returns how many were found. */
static int luaprof_top(const LuaProf *p, int n, int *idx) {
    if (!p || !p->tab || n <= 0) return 0;
    int found = 0;
    for (int i = 0; i < LUAPROF_SLOTS; i++) {
        if (!p->tab[i].used) continue;
        int at = found;
        if (found < n) {
            found++;
        } else if (p->tab[i].ns > p->tab[idx[n - 1]].ns) {
            at = n - 1;
        } else {
            continue;
        }
        while (at > 0 && p->tab[idx[at - 1]].ns < p->tab[i].ns) {
            idx[at] = idx[at - 1];
            at--;
        }
        idx[at] = i;
    }
    return found;
}

/* Copies text for the report: only printable ASCII, so the line is always valid text for Java (a cut name could end in half a character). */
static void luaprof_clean(char *out, size_t cap, const char *in) {
    size_t i = 0;
    for (; in[i] && i + 1 < cap; i++) {
        unsigned char c = (unsigned char)in[i];
        out[i] = (c >= 32 && c < 127) ? (char)c : '?';
    }
    out[i] = 0;
}

/* One line for the report: "ns<TAB>samples<TAB>name<TAB>src:line<TAB>callers"; callers is "name@src:line=ns;name@src:line=ns" (12.2.0 beta 81), empty when none. */
static void luaprof_format(const LuaProf *p, int i, char *buf, size_t cap) {
    const LuaProfEntry *e = &p->tab[i];
    char name[sizeof(e->name)], src[sizeof(e->src)];
    luaprof_clean(name, sizeof(name), e->name);
    luaprof_clean(src, sizeof(src), e->src);
    int n = snprintf(buf, cap, "%lld\t%lld\t%s\t%s:%d\t", e->ns, e->samples, name, src, e->line);
    if (n < 0 || (size_t)n >= cap) return;
    size_t pos = (size_t)n;
    int first = 1;
    for (int k = 0; k < LUAPROF_CALLERS; k++) {
        const LuaProfCaller *c = &e->callers[k];
        if (!c->used) continue;
        char cn[sizeof(c->name)], cs[sizeof(c->src)];
        luaprof_clean(cn, sizeof(cn), c->name);
        luaprof_clean(cs, sizeof(cs), c->src);
        int w = snprintf(buf + pos, cap - pos, "%s%s@%s:%d=%lld", first ? "" : ";", cn, cs, c->line, c->ns);
        if (w < 0 || (size_t)w >= cap - pos) break;
        pos += (size_t)w;
        first = 0;
    }
}

#endif
