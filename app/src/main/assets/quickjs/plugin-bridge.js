(function (host) {
    "use strict";
    const global = globalThis;
    delete global.__materialBoardHost;
    // 12.1.0 alpha 26: native helper that turns a plain list of numbers into an ArrayBuffer of doubles (see plugin_quickjs.c)
    const hostPack = global.__materialBoardPack;
    delete global.__materialBoardPack;

    const parse = JSON.parse;
    const stringify = JSON.stringify;
    const keys = Object.keys;
    const define = Object.defineProperty;
    const withoutPrototype = Object.setPrototypeOf;
    const isArray = Array.isArray;
    const finite = Number.isFinite;
    const number = Number;
    const string = String;
    const ErrorType = Error;
    const apply = Reflect.apply;
    const callbacks = new Map();
    const getCallback = callbacks.get.bind(callbacks);
    const setCallback = callbacks.set.bind(callbacks);
    const deleteCallback = callbacks.delete.bind(callbacks);
    let nextCallback = 1;

    // 12.1.0 alpha 19, changed in alpha 20: a long list of numbers, or a Float32Array / Float64Array / Int32Array, goes from a
    // plugin to the keyboard as bytes instead of text. In the JSON of the call it is only a small marker ["p", n]. The bytes
    // follow the JSON text, outside it: U+0001, the kind letter, the length, ":" and then one character per byte (0 to 255).
    // JSON.stringify never writes a raw U+0001, so the keyboard can find where the JSON ends. Alpha 19 put the bytes inside the
    // JSON, where every byte below 32 needed an escape that the parser on the Android side was slow to read.
    // The keyboard sets __kbPack before this file runs (the switch "Packed number lists for QuickJS plugins").
    const F64 = Float64Array;
    const F32 = Float32Array;
    const I32 = Int32Array;
    const U8 = Uint8Array;
    const fromCharCode = String.fromCharCode;
    const PACK_MIN = 64;
    const PACK_MAX = 100000;
    const littleEndian = new U8(new F64([1]).buffer)[7] === 0x3f;
    const pack = global.__kbPack === true && littleEndian;
    delete global.__kbPack;
    // 12.1.0 alpha 26: the lists go to the keyboard as raw bytes. The native side copies the bytes of a Float32Array, Float64Array
    // or Int32Array, and a plain list of numbers is read by C code, so no script loop and no byte-to-text step is run. The call is
    // host(id, json, lists) with lists = [kind, buffer, kind, buffer ...]. The keyboard sets __kbRaw (the switch "Raw bytes for
    // QuickJS number lists"); with it off the older text form above is sent.
    const raw = pack && global.__kbRaw === true && typeof hostPack === "function";
    delete global.__kbRaw;
    // true only while the arguments of a call to the keyboard are encoded; the answer of a callback is encoded without packing
    let packing = false;
    // kind letter and byte text of every list packed in the call being encoded, one after the other
    let side = null;

    function bytesText(view) {
        const bytes = new U8(view.buffer, view.byteOffset, view.byteLength);
        let text = "";
        // small chunks: every argument of apply sits on the native stack
        for (let i = 0; i < bytes.length; i += 1024) text += apply(fromCharCode, null, bytes.subarray(i, i + 1024));
        return text;
    }

    function packed(kind, view) {
        if (side === null) side = [];
        side.push(kind, raw ? view : bytesText(view));
        return tuple("p", side.length / 2 - 1);
    }

    // undefined = not a list this path takes: the ordinary encoding follows
    function packList(value) {
        if (value instanceof F32) return packed("F", value);
        if (value instanceof F64) return packed("D", value);
        if (value instanceof I32) return packed("I", value);
        if (!isArray(value) || value.length < PACK_MIN) return undefined;
        if (raw) {
            // undefined when an item is not a number: the ordinary encoding follows
            const buffer = hostPack(value);
            return buffer === undefined ? undefined : packed("d", buffer);
        }
        const n = value.length < PACK_MAX ? value.length : PACK_MAX;
        const numbers = new F64(n);
        for (let i = 0; i < n; i++) {
            const item = value[i];
            if (typeof item !== "number") return undefined;
            numbers[i] = item;
        }
        return packed("d", numbers);
    }

    // Prevent a plugin's Array.prototype.toJSON from changing the wire format.
    function tuple(...items) {
        return withoutPrototype(items, null);
    }

    function encode(value, depth) {
        if (depth > 32 || value === null) return null;
        switch (typeof value) {
            case "undefined": return tuple("u");
            case "number": return finite(value) ? value : tuple("n", string(value));
            case "string":
            case "boolean": return value;
            case "function": {
                const id = nextCallback++;
                if (id > 2147483647) throw new ErrorType("Too many QuickJS callbacks");
                setCallback(id, value);
                return tuple("f", id);
            }
            case "object": {
                if (packing) {
                    const list = packList(value);
                    if (list !== undefined) return list;
                }
                const result = tuple();
                if (isArray(value)) {
                    for (let i = 0; i < value.length && i < 100000; i++) {
                        result[i] = encode(value[i], depth + 1);
                    }
                    return tuple("a", result);
                }
                const names = keys(value);
                for (let i = 0; i < names.length && i < 100000; i++) {
                    const name = names[i];
                    result[i] = tuple(name, encode(value[name], depth + 1));
                }
                return tuple("o", result);
            }
            default: return string(value);
        }
    }

    function installProperty(object, name, value) {
        // Define an own data property even for a key such as "__proto__".
        define(object, name, { __proto__: null, value, writable: true, configurable: true, enumerable: true });
    }

    function decode(value) {
        if (!isArray(value)) return value;
        switch (value[0]) {
            case "u": return undefined;
            case "n": return number(value[1]);
            case "f": return getCallback(value[1]);
            case "j":
                try { return parse(value[1]); } catch (_) { return undefined; }
            case "a": {
                const array = [];
                const items = value[1];
                for (let i = 0; i < items.length; i++) installProperty(array, i, decode(items[i]));
                return array;
            }
            case "o": {
                const object = {};
                const entries = value[1];
                for (let i = 0; i < entries.length; i++) {
                    const key = entries[i][0];
                    const item = entries[i][1];
                    const decoded = decode(item);
                    if (decoded !== undefined || !isArray(item) || item[0] !== "j") {
                        installProperty(object, key, decoded);
                    }
                }
                return object;
            }
            case "b": {
                const id = value[1];
                const binding = function (...args) {
                    const wire = tuple();
                    side = null;
                    packing = pack;
                    try {
                        for (let i = 0; i < args.length; i++) wire[i] = encode(args[i], 0);
                    } finally {
                        packing = false;
                    }
                    let text = stringify(wire);
                    let lists;
                    if (side !== null) {
                        lists = side;
                        side = null;
                        if (!raw) {
                            for (let i = 0; i < lists.length; i += 2) text += "\u0001" + lists[i] + lists[i + 1].length + ":" + lists[i + 1];
                            lists = undefined;
                        }
                    }
                    const reply = parse(lists === undefined ? host(id, text) : host(id, text, lists));
                    if (!reply[0]) throw new ErrorType(reply[1]);
                    return decode(reply[1]);
                };
                define(binding, "name", { __proto__: null, value: value[2] });
                return binding;
            }
            default: throw new ErrorType("Unknown QuickJS host value");
        }
    }

    return function (request) {
        const command = parse(request);
        if (command[0] === "install") {
            const bindings = decode(command[1]);
            const names = keys(bindings);
            for (let i = 0; i < names.length; i++) installProperty(global, names[i], bindings[names[i]]);
            return "[null]";
        }
        const expired = command[3];
        for (let i = 0; i < expired.length; i++) deleteCallback(expired[i]);
        const result = apply(getCallback(command[1]), global, decode(command[2]));
        return command[4] ? stringify(tuple(encode(result, 0))) : "[null]";
    };
})(globalThis.__materialBoardHost);
