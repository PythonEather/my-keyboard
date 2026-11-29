// Stops the build when KeyboardSettings has too many constructor arguments.
//
// In the compiled app one constructor call can pass 255 words (a Long takes two, `this` takes one). KeyboardSettings has an argument
// for every setting, plus a mask argument for every 32 of them for the default-argument constructor and copy(). 11.2.45 was at 253,
// 11.2.46 added nine more, the call was cut, and the app crashed as soon as it started. The unit tests and the build could not see it.
//
// When this fails: put the settings of one feature into one small data class (see KeyboardSettingGroups.kt) instead of adding more fields.
import { readFileSync } from "node:fs";

const FILE = "app/src/main/java/com/expressive/keyboard/KeyboardSettings.kt";
const LIMIT = 245;   // the app breaks at 255; this count is about two above the compiled one, and 245 leaves room for the next feature

const lines = readFileSync(FILE, "utf8").split("\n");
const start = lines.findIndex((l) => l.startsWith("data class KeyboardSettings("));
if (start < 0) { console.error("check-settings-size: cannot find `data class KeyboardSettings(` in " + FILE); process.exit(1); }
let n = 0, wide = 0;
for (let i = start + 1; i < lines.length && !lines[i].startsWith(")"); i++) {
  const m = /^\s+val\s+\w+\s*:\s*([^=]+?)\s*=/.exec(lines[i]);
  if (!m) continue;
  n++;
  if (m[1] === "Long" || m[1] === "Double") wide++;
}
if (n < 100) { console.error("check-settings-size: found only " + n + " settings, the file layout has changed; fix this script"); process.exit(1); }
const masks = Math.ceil(n / 32);
const words = 1 + n + wide + masks + 1;   // this + arguments + masks + the marker of the default-argument constructor
console.log("KeyboardSettings: " + n + " settings (" + wide + " wide) -> " + words + " words in the widest call, limit " + LIMIT + " (the app breaks at 255)");
if (words > LIMIT) {
  console.error("KeyboardSettings is too big: group the settings of one feature into one small data class (see KeyboardSettingGroups.kt).");
  process.exit(1);
}
