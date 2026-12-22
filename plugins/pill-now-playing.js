/* @plugin
{ "id": "my.pill.music", "name": "Now Playing Pill", "icon": "🎵", "scriptEngine": "quickjs",
  "display": "floating", "permissions": ["media", "notifications", "screen", "overlay"] }
*/
var open = false, big = false, song = "", dismissed = "", note = "";

function show(seconds) {
  if (open) { kb.refresh(); return; }
  big = false;
  kb.screenOpen({ panel: "np", shape: "pill", width: 320, height: 64,
                  animIn: "spring", animOut: "fade", overApps: true,
                  timeout: seconds || 0 });
  if (!kb.overlayAllowed()) kb.requestOverlay();
}

kb.addPanel({ id: "np", title: "Now playing", icon: "🎵", render: function () {
  if (note) return [{ type: "text", text: "🔔 " + note, center: true, bold: true }];
  var s = kb.media.state(), art = kb.media.art();
  var row = [];
  if (art) row.push({ type: "image", src: art, size: big ? 72 : 40, onClick: resize });
  row.push({ type: "button", text: (s.title || "Music").slice(0, 14), onClick: resize });
  row.push({ type: "button", text: s.playing ? "⏸" : "▶", onClick: function () { kb.media.toggle(); } });
  if (big) row.push({ type: "button", text: "⏭", onClick: function () { kb.media.next(); } });
  return [{ type: "row", children: row }];
} });

function resize() {
  big = !big;
  kb.screenResize(big ? 360 : 320, big ? 140 : 64);
  kb.refresh();
}

kb.on("screen", function (e) {
  open = e.open;
  if (e.reason === "dismissed") dismissed = song;
  if (!e.open) {
    var wasNote = note !== "";
    note = "";
    if (wasNote && e.reason === "timeout" && kb.media.state().playing && song !== dismissed) show();
  }
});

kb.on("media", function (m) {
  var next = m.title + "|" + m.artist;
  var changed = next !== song;
  song = next;
  if (changed) note = "";
  if (m.playing && !open && song !== dismissed) show();
  if (open) kb.refresh();
});

kb.on("notification", function (n) {
  note = n.app.slice(0, 24);
  show(open ? 0 : 6);
});
