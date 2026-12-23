// Import on the Typing page. Any function may be left out; returning nothing keeps the built-in result.
engine.register({
  correct: function (e) { return { teh: "the", im: "I'm" }[e.word.toLowerCase()]; },
  suggest: function (e) { if (e.word === "hel") return ["hello", "help", "helmet"]; },
  swipe: function (e) { return e.words; }
});
