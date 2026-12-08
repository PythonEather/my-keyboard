/* @plugin
{
  "id": "builtin.calculator",
  "name": "Калькулятор",
  "version": "1.0",
  "author": "Expressive Keyboard",
  "description": "Мод: калькулятор прямо в клавиатуре. Результат вставляется в поле одной кнопкой.",
  "icon": "@calc",
  "scriptEngine": "quickjs"
}
*/

var expr = "";
var result = "";

// Small recursive-descent parser instead of Function("return …"): no script compiling on every key press, and nothing is evaluated.
// Grammar: sum = product { (+|-) product } ; product = unary { (*|/) unary } ; unary = [+|-] unary | atom ; atom = number | "(" sum ")" , then any number of "%".
function calc(s) {
  var t = s.replace(/×/g, "*").replace(/÷/g, "/").replace(/,/g, ".").replace(/−/g, "-");
  var n = t.length, i = 0;
  if (!n) return null;

  function space() { while (i < n && /\s/.test(t.charAt(i))) i++; }
  function fail() { throw 0; }

  function number() {
    var j = i;
    while (j < n && t.charAt(j) >= "0" && t.charAt(j) <= "9") j++;
    if (t.charAt(j) === ".") { j++; while (j < n && t.charAt(j) >= "0" && t.charAt(j) <= "9") j++; }
    if (j === i || (j === i + 1 && t.charAt(i) === ".")) fail();
    var v = parseFloat(t.substring(i, j));
    i = j;
    return v;
  }

  function atom() {
    space();
    var v;
    if (t.charAt(i) === "(") { i++; v = sum(); space(); if (t.charAt(i) !== ")") fail(); i++; }
    else v = number();
    space();
    while (t.charAt(i) === "%") { v /= 100; i++; space(); }
    return v;
  }

  function unary() {
    space();
    var c = t.charAt(i);
    if (c === "-") { i++; return -unary(); }
    if (c === "+") { i++; return unary(); }
    return atom();
  }

  function product() {
    var v = unary();
    for (;;) {
      space();
      var c = t.charAt(i);
      if (c === "*") { i++; v *= unary(); }
      else if (c === "/") { i++; v /= unary(); }
      else return v;
    }
  }

  function sum() {
    var v = product();
    for (;;) {
      space();
      var c = t.charAt(i);
      if (c === "+") { i++; v += product(); }
      else if (c === "-") { i++; v -= product(); }
      else return v;
    }
  }

  try {
    var v = sum();
    space();
    if (i < n || !isFinite(v)) return null;
    return String(Math.round(v * 1e10) / 1e10);
  } catch (e) {
    return null;
  }
}

function press(k) {
  if (k === "C") { expr = ""; result = ""; }
  else if (k === "⌫") expr = expr.slice(0, -1);
  else if (k === "=") { var r = calc(expr); if (r !== null) { expr = r; result = ""; } }
  else expr += k;
  if (k !== "=") { var p = calc(expr); result = p === null || p === expr ? "" : p; }
  kb.refresh();
}

kb.addPanel({
  id: "calc",
  title: "Калькулятор",
  icon: "@calc",
  render: function () {
    return [
      { type: "text", text: expr || "0", size: 26, bold: true },
      { type: "text", text: result ? "= " + result : " ", size: 15 },
      // ровно 4 колонки: иначе на другом dpi в ряд помещается 5 кнопок и раскладка «прыгает»
      { type: "grid", columns: 4, height: 42,
        items: ["7", "8", "9", "÷", "4", "5", "6", "×", "1", "2", "3", "-", "0", ".", "%", "+", "(", ")", "C", "⌫"],
        onClick: function (k) { press(k); } },
      { type: "row", children: [
        { type: "button", text: "=", accent: true, onClick: function () { press("="); } },
        { type: "button", text: "Вставить", icon: "@send", onClick: function () {
          var r = calc(expr);
          if (r !== null) kb.commit(r);
        } },
        { type: "button", text: "Вставить с примером", onClick: function () {
          var r = calc(expr);
          if (r !== null) kb.commit(expr + " = " + r);
        } }
      ] }
    ];
  }
});
