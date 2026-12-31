#!/usr/bin/env python3
"""Builds docs/pocketlight/ from the repo's Markdown files. Needs pandoc. Run from the repo root."""
import html, json, re, subprocess, pathlib
GH = 'https://github.com/PythonEather/my-keyboard/blob/main/'
OUT = pathlib.Path('docs/pocketlight'); OUT.mkdir(exist_ok=True)
PAGES = [('engine', 'Engine manual', 'docs/POCKETLIGHT.md'), ('api', 'Scripting API', 'PLUGINS.md'),
         ('rendering', 'Rendering', 'docs/RENDERING.md'), ('mcp', 'AI tools (MCP)', 'docs/MCP.md')]
NAMES = {pathlib.Path(src).name: key + '.html' for key, _, src in PAGES}

REQ = '''<h2 id="requirements">Phone requirements</h2>
<div class="scroll"><table><tr><th></th><th>Minimum</th><th>Decent</th><th>Recommended (heavy scenes)</th></tr>
<tr><th>RAM</th><td>2 GB</td><td>3 GB</td><td>4 GB</td></tr>
<tr><th>Chip</th><td>Helio G25</td><td>Helio G35 or G36</td><td>Helio G81</td></tr>
<tr><th>Android</th><td>8</td><td>8</td><td>9 (long-term support)</td></tr>
<tr><th>OpenGL ES</th><td>3.1</td><td>3.2 (long-term support)</td><td>3.2</td></tr></table></div>
<p>The G36 can struggle at 90 fps. ARM phones only. Speed depends on your game.</p>'''

TOOLS = '''<h2 id="tools">3D tools built into the app</h2>
<p>PocketLight has its own 3D mesh and model editor on the phone. No computer and no outside modelling app needed.</p>
<ul>
<li><b>Mesh editor:</b> vertex, edge and face editing, extrude, inset, bevel, loop cut, knife, bridge and merge.</li>
<li><b>Modifiers:</b> mirror, array, solidify, subdivide and camouflage.</li>
<li><b>Texturing:</b> UV unwrap and texture painting.</li>
<li><b>Rigging and animation:</b> bones, keyframe clips and easing.</li>
<li><b>Models in and out:</b> the editor saves .glb, and you can import .glb, .gltf and .obj.</li>
<li><b>Scene editor:</b> move, rotate and scale objects, paint terrain, set sky and fog, then press Play.</li>
<li><b>Shaders and sound:</b> GLSL shader editor, node graph and Sound Lab.</li>
<li><b>Game code:</b> Lua or JavaScript, with physics, vehicles, joints, particles and bot path finding.</li>
</ul>'''

HOME = '''<h1>PocketLight documentation</h1>
<p>PocketLight is a game engine inside Expressive Keyboard Pro, an Android keyboard. You build, play and test games on the phone itself, with no computer.</p>
<ul><li>A landscape Studio with a scene editor, mesh editor, shader editor and Sound Lab.</li>
<li>Games in Lua or JavaScript, with physics.</li>
<li>Optional MCP access so an AI assistant can help. It is off by default.</li></ul>
<h2 id="2d">2D and 2.5D (coming in 12.3, in beta now)</h2>
<ul><li>2D top-down and 2.5D isometric scenes with tiles and terrain.</li>
<li>An Atlas editor for sprites and animation, including 3D models turned into sprites.</li>
<li>kb.world2d with physics, and a floating, resizable Game window that runs while the editor stays open.</li>
<li>Maps up to 4096 x 4096 tiles (how big depends on the phone), fog of war, a minimap and height tools.</li></ul>
<p><img src="../img/scene25d.webp" alt="2.5D isometric map editor"></p>
''' + TOOLS + REQ + '<h2 id="manuals">Manuals</h2><ul>' + ''.join(f'<li><a href="{k}.html">{t}</a></li>' for k, t, _ in PAGES) + '</ul>'

def link(m):
    url = m.group(1)
    if url.startswith(('#', 'http', 'mailto:')): return m.group(0)
    path, _, frag = url.partition('#')
    name = pathlib.Path(path).name
    new = NAMES.get(name) or GH + (name if name in ('README.md', 'CHANGELOG.md') else 'docs/' + name)
    return f'href="{new}{"#" + frag if frag else ""}"'

bodies = {'index': ('Overview', HOME)}
for key, title, src in PAGES:
    out = subprocess.run(['pandoc', '-f', 'gfm-raw_html', '-t', 'html', '--wrap=none', src], capture_output=True, text=True, check=True).stdout
    out = re.sub(r'href="([^"]*)"', link, out)
    out = re.sub(r'<table(.*?)</table>', r'<div class="scroll"><table\1</table></div>', out, flags=re.S)
    bodies[key] = (title, out)

index = []
for key, (title, body) in bodies.items():
    for level, ident, text in re.findall(r'<h([23]) id="([^"]+)">(.*?)</h\1>', body, re.S):
        index.append([html.unescape(re.sub('<[^>]+>', '', text)), f'{key}.html#{ident}', title])

for key, (title, body) in bodies.items():
    nav = ''.join(f'<a href="{k}.html"{" class=on" if k == key else ""}>{t}</a>' for k, (t, _) in bodies.items())
    toc = ''.join(f'<a href="#{i}">{t}</a>' for i, t in re.findall(r'<h2 id="([^"]+)">(.*?)</h2>', body, re.S))
    (OUT / f'{key}.html').write_text(f'''<!doctype html><html lang="en"><head><meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1,viewport-fit=cover"><title>{title} · PocketLight docs</title>
<meta name="description" content="PocketLight docs: a game engine inside an Android keyboard. {title}, Studio, 3D mesh editor, Lua and JavaScript scripting, phone requirements.">
<link rel="canonical" href="https://pythoneather.github.io/my-keyboard/pocketlight/{"" if key=="index" else key+".html"}">
<link rel="stylesheet" href="docs.css"></head><body>
<header><a href="../">Expressive Keyboard Pro</a><a href="index.html">PocketLight docs</a></header>
<div class="wrap"><aside><details id="menu" open><summary>Menu</summary>
<input id="q" type="search" placeholder="Search headings" aria-label="Search headings"><div id="hits"></div>
<nav>{nav}</nav><p>On this page</p><nav>{toc}</nav></details></aside>
<main>{body}</main></div><script src="search.js"></script></body></html>''')

(OUT / 'search.js').write_text('const I=' + json.dumps(index, ensure_ascii=False) + ''';
const q=document.getElementById('q'),h=document.getElementById('hits');
if(innerWidth<800)document.getElementById('menu').open=false;
q.oninput=()=>{const s=q.value.trim().toLowerCase();h.textContent='';if(!s)return;
for(const[t,u,p]of I.filter(x=>x[0].toLowerCase().includes(s)).slice(0,30)){const a=document.createElement('a');a.href=u;a.textContent=t+' · '+p;h.append(a)}};
''')
(OUT / 'docs.css').write_text(''':root{color-scheme:light dark;--bg:#faeaec;--s:#fff7f6;--ink:#241a1b;--p:#8f4954}
@media(prefers-color-scheme:dark){:root{--bg:#1c1215;--s:#2b1d21;--ink:#f8e6e9;--p:#ffb1bd}}
body{margin:0;background:var(--bg);color:var(--ink);font:16px/1.6 system-ui,sans-serif}a{color:var(--p)}
header{display:flex;gap:16px;flex-wrap:wrap;padding:12px 16px;background:var(--s)}
.wrap{display:flex;gap:24px;max-width:1200px;margin:auto;padding:16px}aside{width:240px;flex:none}
aside nav a,#hits a{display:block;padding:3px 0;text-decoration:none}a.on{font-weight:700}
input{width:100%;box-sizing:border-box;padding:8px;border-radius:10px;border:1px solid var(--p);background:var(--bg);color:var(--ink)}
main img{max-width:100%;height:auto;border-radius:16px}main{min-width:0;flex:1;overflow-wrap:anywhere}pre{background:var(--s);padding:12px;border-radius:10px;overflow-x:auto}
code{font-size:.9em}.scroll{overflow-x:auto}table{border-collapse:collapse}td,th{border:1px solid var(--s);padding:6px 10px;text-align:left;vertical-align:top;overflow-wrap:normal}
@media(max-width:800px){.wrap{display:block}aside{width:auto;margin-bottom:16px}}
''')

# the front page
p = pathlib.Path('docs/index.html'); s = p.read_text()
if 'id="upcoming"' not in s:
    def sub(a, b, n=1):
        global s
        assert s.count(a) == n, (a, s.count(a)); s = s.replace(a, b)
    sub('<section id="features">', '<section id="upcoming">\n<h2>2D and 2.5D are coming</h2>\n<p>Coming in 12.3 and in beta now: 2D top-down and 2.5D isometric scenes, an Atlas editor for sprites, and 2D physics.</p>\n' + REQ.replace('<h2 id="requirements">Phone requirements</h2>', '<h3>PocketLight phone requirements</h3>') + '\n<p><a class="btn go" href="pocketlight/">Read the PocketLight docs</a></p>\n</section>\n\n<section id="features">')
    sub('<a class="btn" href="#features">Features</a>', '<a class="btn" href="#features">Features</a><a class="btn" href="pocketlight/">Docs</a>')
    sub('x86 devices and emulators are not supported. 3D speed depends on your phone.', 'x86 devices and emulators are not supported. For games, see the <a href="pocketlight/#requirements">PocketLight phone requirements</a>.')
    sub('PocketLight, a 3D game engine."', 'PocketLight, a 3D game engine with its own Studio. 2D and 2.5D are coming in 12.3."')
    sub('</style>', '.scroll{overflow-x:auto}#upcoming table{border-collapse:collapse}#upcoming td,#upcoming th{border:1px solid var(--sc);padding:6px 12px;text-align:left}\n</style>')
    p.write_text(s)
p = pathlib.Path('docs/llms.txt'); t = p.read_text()
if 'pocketlight/' not in t:
    p.write_text(t.replace('## Docs\n', '## Docs\n- [PocketLight docs site](https://pythoneather.github.io/my-keyboard/pocketlight/): manuals and phone requirements; 2D and 2.5D are in beta for 12.3\n', 1))
