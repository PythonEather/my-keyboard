/* @plugin
{ "id": "my.typing_engine", "name": "My typing engine", "permissions": ["read_text"] }
*/
// Edit these lists. Returning nothing keeps the built-in engine's result.
var FIX = { "teh": "the", "u": "you", "im": "I'm" };
var NEXT = { "good": ["morning", "night", "luck"], "thank": ["you", "God", "goodness"] };
var WORDS = ["hello", "help", "because", "tomorrow", "keyboard"];

kb.on("engine_correct", function (e) {
  return FIX[e.word.toLowerCase()];
});
kb.on("engine_suggest", function (e) {
  if (!e.word) return NEXT[e.previous.toLowerCase()];
  var w = e.word.toLowerCase();
  return WORDS.filter(function (x) { return x.indexOf(w) === 0; }).slice(0, 3);
});
kb.on("engine_swipe", function (e) {
  var mine = e.words.filter(function (x) { return WORDS.indexOf(x) >= 0; });
  return mine.concat(e.words.filter(function (x) { return WORDS.indexOf(x) < 0; }));
});
