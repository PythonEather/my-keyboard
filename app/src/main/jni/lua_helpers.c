/*
 * 12.1.0 alpha 21: native helpers for Lua plugins.
 *
 *   kb.json.decode(text)   the same parser as the one in plugin-bridge.lua, written in C (same results, same error texts)
 *   kb.vec3, kb.quat, kb.mat4   vector, quaternion and 4x4 matrix math on plain Lua tables of numbers
 *   kb.clock()          (12.1.0 beta 20) milliseconds on the phone's monotonic clock, as a number with a fraction. Two calls give a time span
 *   kb.noise            (12.1.0 alpha 27) hash, value noise, fbm and ridged noise: the same arithmetic, in the same order, as the usual Lua code
 *
 * Nothing here touches Java. All memory comes from the Lua allocator (luaL_Buffer, lua tables), so the memory limit of the
 * runtime applies and an error never leaks anything.
 *
 * Matrices are 16 numbers in column-major order, like OpenGL: m[1..4] is the first column, and the translation sits in
 * m[13], m[14], m[15]. A vector is { x, y, z }, a quaternion is { x, y, z, w }. Every function that returns a table takes
 * an optional last argument `out`: that table is filled and returned instead of a new one (no garbage in a frame loop).
 */
#if defined(__clang__)
#pragma clang fp contract(off)   /* kb.noise must round exactly as the Lua code does: no fused multiply-add (alpha 27) */
#endif
#include <math.h>
#include <stdint.h>
#include <stdlib.h>
#include <string.h>
#include <time.h>

#include "lua/lua.h"
#include "lua/lauxlib.h"

int kbh_json_decode(lua_State *L);
int kbh_open(lua_State *L);

/* ------------------------------------------------------------------ JSON decode */

#define JSON_MAX_DEPTH 200

typedef struct {
    lua_State *L;
    const unsigned char *s;
    size_t n;
} Json;

static void jfail(lua_State *L, const char *message) {
    lua_pushstring(L, message);
    lua_error(L);
}

static void jfail_at(lua_State *L, const char *message, size_t index) {
    lua_pushfstring(L, "%s %I", message, (lua_Integer)index + 1);   /* positions count from 1, as in the Lua parser */
    lua_error(L);
}

static int is_digit(int c) {
    return c >= '0' && c <= '9';
}

static size_t jskip(const Json *j, size_t i) {
    while (i < j->n && (j->s[i] == ' ' || j->s[i] == '\t' || j->s[i] == '\r' || j->s[i] == '\n')) i++;
    return i;
}

static int hex_value(int c) {
    if (c >= '0' && c <= '9') return c - '0';
    if (c >= 'a' && c <= 'f') return c - 'a' + 10;
    if (c >= 'A' && c <= 'F') return c - 'A' + 10;
    return -1;
}

/* Four hex digits at s[0..3], or -1. */
static int hex4(const unsigned char *s) {
    int v = 0;
    for (int k = 0; k < 4; k++) {
        int h = hex_value(s[k]);
        if (h < 0) return -1;
        v = (v << 4) | h;
    }
    return v;
}

static size_t utf8_put(unsigned code, char *out) {
    if (code < 0x80) {
        out[0] = (char)code;
        return 1;
    }
    if (code < 0x800) {
        out[0] = (char)(0xC0 | (code >> 6));
        out[1] = (char)(0x80 | (code & 0x3F));
        return 2;
    }
    if (code < 0x10000) {
        out[0] = (char)(0xE0 | (code >> 12));
        out[1] = (char)(0x80 | ((code >> 6) & 0x3F));
        out[2] = (char)(0x80 | (code & 0x3F));
        return 3;
    }
    out[0] = (char)(0xF0 | (code >> 18));
    out[1] = (char)(0x80 | ((code >> 12) & 0x3F));
    out[2] = (char)(0x80 | ((code >> 6) & 0x3F));
    out[3] = (char)(0x80 | (code & 0x3F));
    return 4;
}

/* s[i] is the opening quote. Pushes the string, returns the index after the closing quote. */
static size_t jstring(Json *j, size_t i) {
    lua_State *L = j->L;
    const unsigned char *s = j->s;
    size_t n = j->n;
    size_t start = i + 1, k = start;

    while (k < n && s[k] != '"' && s[k] != '\\') k++;
    if (k >= n) jfail(L, "unterminated string");
    if (s[k] == '"') {   /* the usual case: no escape */
        lua_pushlstring(L, (const char *)s + start, k - start);
        return k + 1;
    }

    luaL_Buffer b;
    luaL_buffinit(L, &b);
    for (;;) {
        k = start;
        while (k < n && s[k] != '"' && s[k] != '\\') k++;
        if (k >= n) jfail(L, "unterminated string");
        if (k > start) luaL_addlstring(&b, (const char *)s + start, k - start);
        if (s[k] == '"') {
            luaL_pushresult(&b);
            return k + 1;
        }
        if (k + 1 >= n) jfail(L, "bad escape");
        int e = s[k + 1];
        if (e == 'u') {
            if (k + 5 >= n) jfail(L, "bad \\u escape");
            int code = hex4(s + k + 2);
            if (code < 0) jfail(L, "bad \\u escape");
            start = k + 6;
            if (code >= 0xD800 && code <= 0xDBFF && start + 5 < n && s[start] == '\\' && s[start + 1] == 'u') {
                int low = hex4(s + start + 2);
                if (low >= 0xDC00 && low <= 0xDFFF) {
                    code = 0x10000 + (code - 0xD800) * 0x400 + (low - 0xDC00);
                    start += 6;
                }
            }
            if (code >= 0xD800 && code <= 0xDFFF) code = 0xFFFD;   /* a lone surrogate */
            char buf[4];
            luaL_addlstring(&b, buf, utf8_put((unsigned)code, buf));
        } else {
            char c;
            switch (e) {
                case '"': c = '"'; break;
                case '\\': c = '\\'; break;
                case '/': c = '/'; break;
                case 'b': c = '\b'; break;
                case 'f': c = '\f'; break;
                case 'n': c = '\n'; break;
                case 'r': c = '\r'; break;
                case 't': c = '\t'; break;
                default: jfail(L, "bad escape"); c = 0;
            }
            luaL_addchar(&b, c);
            start = k + 2;
        }
    }
}

/* Pushes a Lua number for the JSON number at s[i..]: whole values become integers (5 is 5, not 5.0), as in the Lua parser. */
static size_t jnumber(Json *j, size_t i) {
    lua_State *L = j->L;
    const unsigned char *s = j->s;
    size_t n = j->n;
    size_t k = i;
    /* the same grammar as the Lua pattern ^-?%d+%.?%d*[eE]?[+-]?%d* (more lenient than JSON, and the same as before) */
    if (k < n && s[k] == '-') k++;
    size_t digits = k;
    while (k < n && is_digit(s[k])) k++;
    if (k == digits) jfail_at(L, "unexpected character at", i);
    size_t int_end = k;
    int plain = 1;
    if (k < n && s[k] == '.') { k++; plain = 0; }
    while (k < n && is_digit(s[k])) k++;
    if (k < n && (s[k] == 'e' || s[k] == 'E')) { k++; plain = 0; }
    if (k < n && (s[k] == '+' || s[k] == '-')) { k++; plain = 0; }
    while (k < n && is_digit(s[k])) k++;
    if (k != int_end) plain = 0;

    if (plain && int_end - digits <= 18) {   /* up to 18 digits always fits an integer */
        uint64_t v = 0;
        for (size_t q = digits; q < int_end; q++) v = v * 10 + (uint64_t)(s[q] - '0');
        lua_pushinteger(L, s[i] == '-' ? -(lua_Integer)v : (lua_Integer)v);
        return k;
    }

    double d;
    size_t len = k - i;
    char buf[64];
    if (!plain && len < sizeof(buf)) {   /* a fraction or an exponent: the same strtod that Lua uses */
        memcpy(buf, s + i, len);
        buf[len] = 0;
        char *end;
        d = strtod(buf, &end);
        if (end != buf + len) jfail(L, "bad number");
    } else {   /* a long integer (it may not fit 64 bits) or a very long number: let Lua read it */
        lua_pushlstring(L, (const char *)s + i, len);
        if (lua_stringtonumber(L, lua_tostring(L, -1)) == 0) jfail(L, "bad number");
        lua_remove(L, -2);
        if (lua_isinteger(L, -1)) return k;
        d = lua_tonumber(L, -1);
        lua_pop(L, 1);
    }
    if (d == floor(d) && d >= -9223372036854775808.0 && d < 9223372036854775808.0) lua_pushinteger(L, (lua_Integer)d);
    else lua_pushnumber(L, d);
    return k;
}

static int literal(const Json *j, size_t i, const char *word, size_t length) {
    return i + length <= j->n && memcmp(j->s + i, word, length) == 0;
}

/* Parses the value at *pos. Pushes it and returns 1, or returns 0 for null (nothing is pushed). */
static int jvalue(Json *j, size_t *pos, int depth) {
    lua_State *L = j->L;
    const unsigned char *s = j->s;
    size_t n = j->n;
    if (depth > JSON_MAX_DEPTH || !lua_checkstack(L, 8)) jfail(L, "JSON is nested too deep");
    size_t i = jskip(j, *pos);
    int c = i < n ? s[i] : -1;

    if (c == '{') {
        lua_newtable(L);
        i = jskip(j, i + 1);
        if (i < n && s[i] == '}') {
            *pos = i + 1;
            return 1;
        }
        for (;;) {
            if (!(i < n && s[i] == '"')) jfail(L, "expected a string key");
            i = jstring(j, i);
            i = jskip(j, i);
            if (!(i < n && s[i] == ':')) jfail(L, "expected ':'");
            size_t p = i + 1;
            if (jvalue(j, &p, depth + 1)) lua_rawset(L, -3);   /* a null value leaves the key out */
            else lua_pop(L, 1);
            i = jskip(j, p);
            if (i < n && s[i] == '}') {
                *pos = i + 1;
                return 1;
            }
            if (!(i < n && s[i] == ',')) jfail(L, "expected ',' or '}'");
            i = jskip(j, i + 1);
        }
    }
    if (c == '[') {
        lua_newtable(L);
        lua_Integer count = 0;
        i = jskip(j, i + 1);
        if (i < n && s[i] == ']') {
            *pos = i + 1;
            return 1;
        }
        for (;;) {
            size_t p = i;
            count++;
            if (jvalue(j, &p, depth + 1)) lua_rawseti(L, -2, count);   /* a null leaves a gap, as before */
            i = jskip(j, p);
            if (i < n && s[i] == ']') {
                *pos = i + 1;
                return 1;
            }
            if (!(i < n && s[i] == ',')) jfail(L, "expected ',' or ']'");
            i = i + 1;
        }
    }
    if (c == '"') {
        *pos = jstring(j, i);
        return 1;
    }
    if (c == 't' && literal(j, i, "true", 4)) {
        lua_pushboolean(L, 1);
        *pos = i + 4;
        return 1;
    }
    if (c == 'f' && literal(j, i, "false", 5)) {
        lua_pushboolean(L, 0);
        *pos = i + 5;
        return 1;
    }
    if (c == 'n' && literal(j, i, "null", 4)) {
        *pos = i + 4;
        return 0;
    }
    *pos = jnumber(j, i);
    return 1;
}

/* kb.json.decode(text): parses JSON text into plain tables (null becomes nil). */
int kbh_json_decode(lua_State *L) {
    lua_settop(L, 1);
    size_t n;
    const char *text = luaL_tolstring(L, 1, &n);   /* tostring(text), as the Lua version did; stays on the stack */
    Json j = {L, (const unsigned char *)text, n};
    size_t pos = 0;
    int got = jvalue(&j, &pos, 0);
    if (jskip(&j, pos) < n) jfail(L, "extra data after the JSON value");
    if (!got) lua_pushnil(L);
    return 1;
}

/* ------------------------------------------------------------------ argument helpers */

/* Reads `count` numbers from the table at `arg`. */
static void read_nums(lua_State *L, int arg, int count, double *out) {
    if (!lua_istable(L, arg)) luaL_argerror(L, arg, "a table of numbers expected");
    for (int i = 0; i < count; i++) {
        lua_rawgeti(L, arg, i + 1);
        if (lua_type(L, -1) != LUA_TNUMBER) {
            lua_pop(L, 1);
            luaL_argerror(L, arg, lua_pushfstring(L, "a table of %d numbers expected", count));
        }
        out[i] = lua_tonumber(L, -1);
        lua_pop(L, 1);
    }
}

/* Pushes `count` numbers as a table: into the table at `arg` when one is given (nil or nothing: a new table). */
static int write_nums(lua_State *L, int arg, const double *v, int count) {
    if (arg <= lua_gettop(L) && !lua_isnil(L, arg)) {
        if (!lua_istable(L, arg)) luaL_argerror(L, arg, "a table (or nothing) expected for the result");
        for (int i = 0; i < count; i++) {
            lua_pushnumber(L, v[i]);
            lua_rawseti(L, arg, i + 1);
        }
        lua_pushvalue(L, arg);
    } else {
        lua_createtable(L, count, 0);
        for (int i = 0; i < count; i++) {
            lua_pushnumber(L, v[i]);
            lua_rawseti(L, -2, i + 1);
        }
    }
    return 1;
}

/* ------------------------------------------------------------------ vec3 */

static int vec3_add(lua_State *L) {
    double a[3], b[3], r[3];
    read_nums(L, 1, 3, a);
    read_nums(L, 2, 3, b);
    for (int i = 0; i < 3; i++) r[i] = a[i] + b[i];
    return write_nums(L, 3, r, 3);
}

static int vec3_sub(lua_State *L) {
    double a[3], b[3], r[3];
    read_nums(L, 1, 3, a);
    read_nums(L, 2, 3, b);
    for (int i = 0; i < 3; i++) r[i] = a[i] - b[i];
    return write_nums(L, 3, r, 3);
}

static int vec3_scale(lua_State *L) {
    double a[3], r[3];
    read_nums(L, 1, 3, a);
    double s = luaL_checknumber(L, 2);
    for (int i = 0; i < 3; i++) r[i] = a[i] * s;
    return write_nums(L, 3, r, 3);
}

static int vec3_dot(lua_State *L) {
    double a[3], b[3];
    read_nums(L, 1, 3, a);
    read_nums(L, 2, 3, b);
    lua_pushnumber(L, a[0] * b[0] + a[1] * b[1] + a[2] * b[2]);
    return 1;
}

static void cross3(const double *a, const double *b, double *r) {
    r[0] = a[1] * b[2] - a[2] * b[1];
    r[1] = a[2] * b[0] - a[0] * b[2];
    r[2] = a[0] * b[1] - a[1] * b[0];
}

static int vec3_cross(lua_State *L) {
    double a[3], b[3], r[3];
    read_nums(L, 1, 3, a);
    read_nums(L, 2, 3, b);
    cross3(a, b, r);
    return write_nums(L, 3, r, 3);
}

static int vec3_length(lua_State *L) {
    double a[3];
    read_nums(L, 1, 3, a);
    lua_pushnumber(L, sqrt(a[0] * a[0] + a[1] * a[1] + a[2] * a[2]));
    return 1;
}

static int vec3_distance(lua_State *L) {
    double a[3], b[3];
    read_nums(L, 1, 3, a);
    read_nums(L, 2, 3, b);
    double x = a[0] - b[0], y = a[1] - b[1], z = a[2] - b[2];
    lua_pushnumber(L, sqrt(x * x + y * y + z * z));
    return 1;
}

/* A zero vector stays zero. */
static void normalize3(double *v) {
    double len = sqrt(v[0] * v[0] + v[1] * v[1] + v[2] * v[2]);
    if (len > 0) {
        v[0] /= len;
        v[1] /= len;
        v[2] /= len;
    } else {
        v[0] = v[1] = v[2] = 0;
    }
}

static int vec3_normalize(lua_State *L) {
    double a[3];
    read_nums(L, 1, 3, a);
    normalize3(a);
    return write_nums(L, 2, a, 3);
}

static int vec3_lerp(lua_State *L) {
    double a[3], b[3], r[3];
    read_nums(L, 1, 3, a);
    read_nums(L, 2, 3, b);
    double t = luaL_checknumber(L, 3);
    for (int i = 0; i < 3; i++) r[i] = a[i] + (b[i] - a[i]) * t;
    return write_nums(L, 4, r, 3);
}

/* ------------------------------------------------------------------ quat */

static void quat_mul(const double *a, const double *b, double *r) {   /* a * b: b is applied first */
    double x = a[3] * b[0] + a[0] * b[3] + a[1] * b[2] - a[2] * b[1];
    double y = a[3] * b[1] - a[0] * b[2] + a[1] * b[3] + a[2] * b[0];
    double z = a[3] * b[2] + a[0] * b[1] - a[1] * b[0] + a[2] * b[3];
    double w = a[3] * b[3] - a[0] * b[0] - a[1] * b[1] - a[2] * b[2];
    r[0] = x;
    r[1] = y;
    r[2] = z;
    r[3] = w;
}

static void quat_norm(double *q) {   /* a zero quaternion becomes the identity */
    double len = sqrt(q[0] * q[0] + q[1] * q[1] + q[2] * q[2] + q[3] * q[3]);
    if (len > 0) {
        for (int i = 0; i < 4; i++) q[i] /= len;
    } else {
        q[0] = q[1] = q[2] = 0;
        q[3] = 1;
    }
}

static int quat_identity(lua_State *L) {
    double q[4] = {0, 0, 0, 1};
    return write_nums(L, 1, q, 4);
}

static int quat_from_axis_angle(lua_State *L) {
    double axis[3], q[4];
    read_nums(L, 1, 3, axis);
    double angle = luaL_checknumber(L, 2);
    normalize3(axis);
    double half = angle * 0.5, s = sin(half);
    q[0] = axis[0] * s;
    q[1] = axis[1] * s;
    q[2] = axis[2] * s;
    q[3] = (axis[0] == 0 && axis[1] == 0 && axis[2] == 0) ? 1 : cos(half);
    return write_nums(L, 3, q, 4);
}

static int quat_multiply(lua_State *L) {
    double a[4], b[4], r[4];
    read_nums(L, 1, 4, a);
    read_nums(L, 2, 4, b);
    quat_mul(a, b, r);
    return write_nums(L, 3, r, 4);
}

static int quat_conjugate(lua_State *L) {
    double q[4];
    read_nums(L, 1, 4, q);
    q[0] = -q[0];
    q[1] = -q[1];
    q[2] = -q[2];
    return write_nums(L, 2, q, 4);
}

static int quat_normalize(lua_State *L) {
    double q[4];
    read_nums(L, 1, 4, q);
    quat_norm(q);
    return write_nums(L, 2, q, 4);
}

static int quat_slerp(lua_State *L) {
    double a[4], b[4], r[4];
    read_nums(L, 1, 4, a);
    read_nums(L, 2, 4, b);
    double t = luaL_checknumber(L, 3);
    double cosine = a[0] * b[0] + a[1] * b[1] + a[2] * b[2] + a[3] * b[3];
    if (cosine < 0) {   /* the short way round */
        cosine = -cosine;
        for (int i = 0; i < 4; i++) b[i] = -b[i];
    }
    double wa, wb;
    if (cosine > 0.9995) {   /* nearly the same direction: a straight blend, then normalised */
        wa = 1 - t;
        wb = t;
    } else {
        double angle = acos(cosine), s = sin(angle);
        wa = sin((1 - t) * angle) / s;
        wb = sin(t * angle) / s;
    }
    for (int i = 0; i < 4; i++) r[i] = a[i] * wa + b[i] * wb;
    quat_norm(r);
    return write_nums(L, 4, r, 4);
}

/* Rotates a vector by a unit quaternion. */
static void quat_rotate_vec(const double *q, const double *v, double *r) {
    double t[3];   /* t = 2 * cross(q.xyz, v); v' = v + w * t + cross(q.xyz, t) */
    t[0] = 2 * (q[1] * v[2] - q[2] * v[1]);
    t[1] = 2 * (q[2] * v[0] - q[0] * v[2]);
    t[2] = 2 * (q[0] * v[1] - q[1] * v[0]);
    r[0] = v[0] + q[3] * t[0] + (q[1] * t[2] - q[2] * t[1]);
    r[1] = v[1] + q[3] * t[1] + (q[2] * t[0] - q[0] * t[2]);
    r[2] = v[2] + q[3] * t[2] + (q[0] * t[1] - q[1] * t[0]);
}

static int quat_rotate(lua_State *L) {
    double q[4], v[3], r[3];
    read_nums(L, 1, 4, q);
    read_nums(L, 2, 3, v);
    quat_rotate_vec(q, v, r);
    return write_nums(L, 3, r, 3);
}

/* ------------------------------------------------------------------ mat4 (column-major: element (row, col) is m[col * 4 + row]) */

static void mat_identity(double *m) {
    memset(m, 0, 16 * sizeof(double));
    m[0] = m[5] = m[10] = m[15] = 1;
}

static void mat_mul(const double *a, const double *b, double *r) {   /* a * b: b is applied first */
    double t[16];
    for (int col = 0; col < 4; col++) {
        for (int row = 0; row < 4; row++) {
            t[col * 4 + row] = a[row] * b[col * 4] + a[4 + row] * b[col * 4 + 1] + a[8 + row] * b[col * 4 + 2] + a[12 + row] * b[col * 4 + 3];
        }
    }
    memcpy(r, t, sizeof(t));
}

static int mat4_identity(lua_State *L) {
    double m[16];
    mat_identity(m);
    return write_nums(L, 1, m, 16);
}

static int mat4_multiply(lua_State *L) {
    double a[16], b[16], r[16];
    read_nums(L, 1, 16, a);
    read_nums(L, 2, 16, b);
    mat_mul(a, b, r);
    return write_nums(L, 3, r, 16);
}

/* translation * rotation * scale */
static int mat4_from_trs(lua_State *L) {
    double t[3], q[4], s[3], m[16];
    read_nums(L, 1, 3, t);
    read_nums(L, 2, 4, q);
    read_nums(L, 3, 3, s);
    double xx = q[0] * q[0], yy = q[1] * q[1], zz = q[2] * q[2];
    double xy = q[0] * q[1], xz = q[0] * q[2], yz = q[1] * q[2];
    double wx = q[3] * q[0], wy = q[3] * q[1], wz = q[3] * q[2];
    m[0] = (1 - 2 * (yy + zz)) * s[0];
    m[1] = 2 * (xy + wz) * s[0];
    m[2] = 2 * (xz - wy) * s[0];
    m[3] = 0;
    m[4] = 2 * (xy - wz) * s[1];
    m[5] = (1 - 2 * (xx + zz)) * s[1];
    m[6] = 2 * (yz + wx) * s[1];
    m[7] = 0;
    m[8] = 2 * (xz + wy) * s[2];
    m[9] = 2 * (yz - wx) * s[2];
    m[10] = (1 - 2 * (xx + yy)) * s[2];
    m[11] = 0;
    m[12] = t[0];
    m[13] = t[1];
    m[14] = t[2];
    m[15] = 1;
    return write_nums(L, 4, m, 16);
}

static int mat4_transpose(lua_State *L) {
    double m[16], r[16];
    read_nums(L, 1, 16, m);
    for (int c = 0; c < 4; c++)
        for (int row = 0; row < 4; row++) r[c * 4 + row] = m[row * 4 + c];
    return write_nums(L, 2, r, 16);
}

/* The general inverse by cofactors. Returns 0 when the matrix cannot be inverted. */
static int mat_invert(const double *m, double *out) {
    double inv[16];
    inv[0] = m[5] * m[10] * m[15] - m[5] * m[11] * m[14] - m[9] * m[6] * m[15] + m[9] * m[7] * m[14] + m[13] * m[6] * m[11] - m[13] * m[7] * m[10];
    inv[4] = -m[4] * m[10] * m[15] + m[4] * m[11] * m[14] + m[8] * m[6] * m[15] - m[8] * m[7] * m[14] - m[12] * m[6] * m[11] + m[12] * m[7] * m[10];
    inv[8] = m[4] * m[9] * m[15] - m[4] * m[11] * m[13] - m[8] * m[5] * m[15] + m[8] * m[7] * m[13] + m[12] * m[5] * m[11] - m[12] * m[7] * m[9];
    inv[12] = -m[4] * m[9] * m[14] + m[4] * m[10] * m[13] + m[8] * m[5] * m[14] - m[8] * m[6] * m[13] - m[12] * m[5] * m[10] + m[12] * m[6] * m[9];
    inv[1] = -m[1] * m[10] * m[15] + m[1] * m[11] * m[14] + m[9] * m[2] * m[15] - m[9] * m[3] * m[14] - m[13] * m[2] * m[11] + m[13] * m[3] * m[10];
    inv[5] = m[0] * m[10] * m[15] - m[0] * m[11] * m[14] - m[8] * m[2] * m[15] + m[8] * m[3] * m[14] + m[12] * m[2] * m[11] - m[12] * m[3] * m[10];
    inv[9] = -m[0] * m[9] * m[15] + m[0] * m[11] * m[13] + m[8] * m[1] * m[15] - m[8] * m[3] * m[13] - m[12] * m[1] * m[11] + m[12] * m[3] * m[9];
    inv[13] = m[0] * m[9] * m[14] - m[0] * m[10] * m[13] - m[8] * m[1] * m[14] + m[8] * m[2] * m[13] + m[12] * m[1] * m[10] - m[12] * m[2] * m[9];
    inv[2] = m[1] * m[6] * m[15] - m[1] * m[7] * m[14] - m[5] * m[2] * m[15] + m[5] * m[3] * m[14] + m[13] * m[2] * m[7] - m[13] * m[3] * m[6];
    inv[6] = -m[0] * m[6] * m[15] + m[0] * m[7] * m[14] + m[4] * m[2] * m[15] - m[4] * m[3] * m[14] - m[12] * m[2] * m[7] + m[12] * m[3] * m[6];
    inv[10] = m[0] * m[5] * m[15] - m[0] * m[7] * m[13] - m[4] * m[1] * m[15] + m[4] * m[3] * m[13] + m[12] * m[1] * m[7] - m[12] * m[3] * m[5];
    inv[14] = -m[0] * m[5] * m[14] + m[0] * m[6] * m[13] + m[4] * m[1] * m[14] - m[4] * m[2] * m[13] - m[12] * m[1] * m[6] + m[12] * m[2] * m[5];
    inv[3] = -m[1] * m[6] * m[11] + m[1] * m[7] * m[10] + m[5] * m[2] * m[11] - m[5] * m[3] * m[10] - m[9] * m[2] * m[7] + m[9] * m[3] * m[6];
    inv[7] = m[0] * m[6] * m[11] - m[0] * m[7] * m[10] - m[4] * m[2] * m[11] + m[4] * m[3] * m[10] + m[8] * m[2] * m[7] - m[8] * m[3] * m[6];
    inv[11] = -m[0] * m[5] * m[11] + m[0] * m[7] * m[9] + m[4] * m[1] * m[11] - m[4] * m[3] * m[9] - m[8] * m[1] * m[7] + m[8] * m[3] * m[5];
    inv[15] = m[0] * m[5] * m[10] - m[0] * m[6] * m[9] - m[4] * m[1] * m[10] + m[4] * m[2] * m[9] + m[8] * m[1] * m[6] - m[8] * m[2] * m[5];
    double det = m[0] * inv[0] + m[1] * inv[4] + m[2] * inv[8] + m[3] * inv[12];
    if (det == 0 || !isfinite(det)) return 0;
    double f = 1.0 / det;
    for (int i = 0; i < 16; i++) out[i] = inv[i] * f;
    return 1;
}

/* mat4.invert(m [, out]): the inverse, or nil when there is none. */
static int mat4_invert(lua_State *L) {
    double m[16], r[16];
    read_nums(L, 1, 16, m);
    if (!mat_invert(m, r)) {
        lua_pushnil(L);
        return 1;
    }
    return write_nums(L, 2, r, 16);
}

/* mat4.transformPoint(m, v [, out]): the point with translation, divided by w when w is not 1. */
static int mat4_transform_point(lua_State *L) {
    double m[16], v[3], r[3];
    read_nums(L, 1, 16, m);
    read_nums(L, 2, 3, v);
    r[0] = m[0] * v[0] + m[4] * v[1] + m[8] * v[2] + m[12];
    r[1] = m[1] * v[0] + m[5] * v[1] + m[9] * v[2] + m[13];
    r[2] = m[2] * v[0] + m[6] * v[1] + m[10] * v[2] + m[14];
    double w = m[3] * v[0] + m[7] * v[1] + m[11] * v[2] + m[15];
    if (w != 0 && w != 1) {
        r[0] /= w;
        r[1] /= w;
        r[2] /= w;
    }
    return write_nums(L, 3, r, 3);
}

/* mat4.transformDirection(m, v [, out]): the vector without translation (and without the divide). */
static int mat4_transform_direction(lua_State *L) {
    double m[16], v[3], r[3];
    read_nums(L, 1, 16, m);
    read_nums(L, 2, 3, v);
    r[0] = m[0] * v[0] + m[4] * v[1] + m[8] * v[2];
    r[1] = m[1] * v[0] + m[5] * v[1] + m[9] * v[2];
    r[2] = m[2] * v[0] + m[6] * v[1] + m[10] * v[2];
    return write_nums(L, 3, r, 3);
}

/* mat4.perspective(fovY, aspect, near, far [, out]): fovY in radians, OpenGL clip space (depth -1 to 1). */
static int mat4_perspective(lua_State *L) {
    double fovy = luaL_checknumber(L, 1), aspect = luaL_checknumber(L, 2);
    double near_plane = luaL_checknumber(L, 3), far_plane = luaL_checknumber(L, 4);
    if (!(fovy > 0 && fovy < 3.14159265358979) || aspect == 0 || near_plane == far_plane) {
        return luaL_error(L, "perspective: needs 0 < fovY < pi, aspect not 0 and near not equal to far");
    }
    double m[16], f = 1.0 / tan(fovy * 0.5);
    memset(m, 0, sizeof(m));
    m[0] = f / aspect;
    m[5] = f;
    m[10] = (far_plane + near_plane) / (near_plane - far_plane);
    m[11] = -1;
    m[14] = 2 * far_plane * near_plane / (near_plane - far_plane);
    return write_nums(L, 5, m, 16);
}

/* mat4.lookAt(eye, center, up [, out]): the view matrix of a camera at eye looking at center. */
static int mat4_look_at(lua_State *L) {
    double eye[3], center[3], up[3], f[3], s[3], u[3], m[16];
    read_nums(L, 1, 3, eye);
    read_nums(L, 2, 3, center);
    read_nums(L, 3, 3, up);
    for (int i = 0; i < 3; i++) f[i] = center[i] - eye[i];
    normalize3(f);
    cross3(f, up, s);
    normalize3(s);
    cross3(s, f, u);
    mat_identity(m);
    m[0] = s[0]; m[4] = s[1]; m[8] = s[2];
    m[1] = u[0]; m[5] = u[1]; m[9] = u[2];
    m[2] = -f[0]; m[6] = -f[1]; m[10] = -f[2];
    m[12] = -(s[0] * eye[0] + s[1] * eye[1] + s[2] * eye[2]);
    m[13] = -(u[0] * eye[0] + u[1] * eye[1] + u[2] * eye[2]);
    m[14] = f[0] * eye[0] + f[1] * eye[1] + f[2] * eye[2];
    return write_nums(L, 4, m, 16);
}

/* ------------------------------------------------------------------ noise (12.1.0 alpha 27) */

/*
 * kb.noise.hash(ix, iz)                    an integer lattice point to a number in [0, 1)
 * kb.noise.value(x, z)                     value noise: the four corners of the cell are hashed and blended smoothly
 * kb.noise.fbm(x, z, octaves [, lacunarity, gain, offsetX, offsetZ])      defaults 2.0, 0.5, 17.3, 9.1
 * kb.noise.ridged(x, z, octaves [, lacunarity, gain, offsetX, offsetZ])   defaults 2.0, 0.5, 31.7, -13.9
 *
 * Every operation is done in the same order as in the Lua code documented in PLUGINS.md, so the numbers are identical to it,
 * bit for bit (the file is built with -ffp-contract=off so that no multiply and add is fused). The integers of the hash wrap to
 * 32 bits as the "& 0xFFFFFFFF" of the Lua code does. Octave i of a sum looks at (x * f + i * offsetX, z * f + i * offsetZ).
 */
#define NOISE_MAX_OCTAVES 32

static uint32_t noise_hash(int64_t x, int64_t z) {
    uint32_t h = (uint32_t)x * 374761393u + (uint32_t)z * 668265263u;
    h = (h ^ (h >> 13)) * 1274126177u;
    h ^= h >> 16;
    return h;
}

static double noise_unit(int64_t x, int64_t z) {
    return (double)noise_hash(x, z) / 4294967296.0;
}

/* The cell of a coordinate: its floor as an integer and as a double. Errors for NaN, infinity and values too big for an integer. */
static int64_t noise_cell(lua_State *L, double v, double *floored) {
    double f = floor(v);
    if (!(fabs(f) < 4.0e18)) luaL_error(L, "noise coordinate out of range");
    *floored = f;
    return (int64_t)f;
}

static double noise_value(lua_State *L, double x, double z) {
    double fx, fz;
    int64_t xi = noise_cell(L, x, &fx);
    int64_t zi = noise_cell(L, z, &fz);
    double xf = x - fx, zf = z - fz;
    double u = xf * xf * (3 - 2 * xf), v = zf * zf * (3 - 2 * zf);
    double a = noise_unit(xi, zi), b = noise_unit(xi + 1, zi);
    double c = noise_unit(xi, zi + 1), d = noise_unit(xi + 1, zi + 1);
    return a + (b - a) * u + (c - a) * v + (a - b - c + d) * u * v;
}

static double noise_sum(lua_State *L, double x, double z, int octaves, double lacunarity, double gain, double ox, double oz, int ridged) {
    double s = 0, a = 0.5, f = 1, n = 0;
    for (int i = 0; i < octaves; i++) {
        double v = noise_value(L, x * f + i * ox, z * f + i * oz);
        if (ridged) {
            v = 1 - fabs(2 * v - 1);
            s = s + a * v * v;
        } else {
            s = s + a * v;
        }
        n = n + a;
        a = a * gain;
        f = f * lacunarity;
    }
    return s / n;
}

static int noise_octaves(lua_State *L, int arg) {
    lua_Integer n = luaL_checkinteger(L, arg);
    luaL_argcheck(L, n >= 1 && n <= NOISE_MAX_OCTAVES, arg, "octaves must be 1 to 32");
    return (int)n;
}

static int noise_l_hash(lua_State *L) {
    lua_Integer x = luaL_checkinteger(L, 1), z = luaL_checkinteger(L, 2);
    lua_pushnumber(L, noise_unit((int64_t)x, (int64_t)z));
    return 1;
}

static int noise_l_value(lua_State *L) {
    double x = (double)luaL_checknumber(L, 1), z = (double)luaL_checknumber(L, 2);
    lua_pushnumber(L, noise_value(L, x, z));
    return 1;
}

static int noise_l_sum(lua_State *L, int ridged) {
    double x = (double)luaL_checknumber(L, 1), z = (double)luaL_checknumber(L, 2);
    int octaves = noise_octaves(L, 3);
    double lacunarity = (double)luaL_optnumber(L, 4, 2.0), gain = (double)luaL_optnumber(L, 5, 0.5);
    double ox = (double)luaL_optnumber(L, 6, ridged ? 31.7 : 17.3), oz = (double)luaL_optnumber(L, 7, ridged ? -13.9 : 9.1);
    lua_pushnumber(L, noise_sum(L, x, z, octaves, lacunarity, gain, ox, oz, ridged));
    return 1;
}

static int noise_l_fbm(lua_State *L) { return noise_l_sum(L, 0); }
static int noise_l_ridged(lua_State *L) { return noise_l_sum(L, 1); }

/* ------------------------------------------------------------------ registration */

/* ------------------------------------------------------------------ clock */

/* kb.clock(): the monotonic clock in milliseconds (a number with a fraction of a millisecond). It never goes back, and it does not
 * jump when the user changes the time, so a span between two calls is a real span. It does not touch Java: one system call. */
static int clock_l_now(lua_State *L) {
    struct timespec time;
    clock_gettime(CLOCK_MONOTONIC, &time);
    lua_pushnumber(L, (lua_Number)time.tv_sec * 1000.0 + (lua_Number)time.tv_nsec / 1000000.0);
    return 1;
}

static const luaL_Reg vec3_funcs[] = {
    {"add", vec3_add}, {"sub", vec3_sub}, {"scale", vec3_scale}, {"dot", vec3_dot}, {"cross", vec3_cross},
    {"length", vec3_length}, {"distance", vec3_distance}, {"normalize", vec3_normalize}, {"lerp", vec3_lerp},
    {NULL, NULL}
};

static const luaL_Reg quat_funcs[] = {
    {"identity", quat_identity}, {"fromAxisAngle", quat_from_axis_angle}, {"multiply", quat_multiply},
    {"conjugate", quat_conjugate}, {"normalize", quat_normalize}, {"slerp", quat_slerp}, {"rotate", quat_rotate},
    {NULL, NULL}
};

static const luaL_Reg noise_funcs[] = {
    {"hash", noise_l_hash}, {"value", noise_l_value}, {"fbm", noise_l_fbm}, {"ridged", noise_l_ridged},
    {NULL, NULL}
};

static const luaL_Reg mat4_funcs[] = {
    {"identity", mat4_identity}, {"multiply", mat4_multiply}, {"fromTRS", mat4_from_trs}, {"transpose", mat4_transpose},
    {"invert", mat4_invert}, {"transformPoint", mat4_transform_point}, {"transformDirection", mat4_transform_direction},
    {"perspective", mat4_perspective}, {"lookAt", mat4_look_at},
    {NULL, NULL}
};

/* Pushes { jsonDecode = <C function>, clock = <C function>, vec3 = {...}, quat = {...}, mat4 = {...}, noise = {...} }; plugin-bridge.lua installs them under kb. */
int kbh_open(lua_State *L) {
    lua_createtable(L, 0, 6);
    lua_pushcfunction(L, kbh_json_decode);
    lua_setfield(L, -2, "jsonDecode");
    lua_pushcfunction(L, clock_l_now);
    lua_setfield(L, -2, "clock");
    luaL_newlib(L, vec3_funcs);
    lua_setfield(L, -2, "vec3");
    luaL_newlib(L, quat_funcs);
    lua_setfield(L, -2, "quat");
    luaL_newlib(L, mat4_funcs);
    lua_setfield(L, -2, "mat4");
    luaL_newlib(L, noise_funcs);
    lua_setfield(L, -2, "noise");
    return 1;
}
