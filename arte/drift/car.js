import * as T from './node_modules/three/build/three.module.js'; T.ColorManagement.enabled = false;
export const INK = new T.Color('#090b1c');
// Interpola cada coluna da tabela por uma curva que não passa do ponto.
function pchip(xs, ys) { const n = xs.length, d = [], m = []; for (let i = 0; i < n - 1; i++) d.push((ys[i + 1] - ys[i]) / (xs[i + 1] - xs[i]));
  m[0] = d[0]; m[n - 1] = d[n - 2]; for (let i = 1; i < n - 1; i++) m[i] = d[i - 1] * d[i] <= 0 ? 0 : 2 * d[i - 1] * d[i] / (d[i - 1] + d[i]);
  return (x) => { let i = 0; while (i < n - 2 && x > xs[i + 1]) i++; const h = xs[i + 1] - xs[i], t = (x - xs[i]) / h, a = t * t * (3 - 2 * t), b = t * t * t - 2 * t * t + t, c = t * t * t - t * t; return ys[i] * (1 - a) + ys[i + 1] * a + h * (m[i] * b + m[i + 1] * c); }; }
function loft(rows, ring, N = 90, M = 40) {
  rows = [...rows].sort((a, b) => a[0] - b[0]); const xs = rows.map((r) => r[0]), f = rows[0].slice(1).map((_, k) => pchip(xs, rows.map((r) => r[k + 1])));
  const P = [], I = [], x0 = xs[0], x1 = xs.at(-1), W = 2 * M + 1;
  for (let i = 0; i <= N; i++) { const q = (1 - Math.cos(Math.PI * i / N)) / 2, x = x0 + (x1 - x0) * (q * .6 + i / N * .4); const pts = new T.CatmullRomCurve3(ring(f.map((g) => g(x))).map(([z, y]) => new T.Vector3(0, y, z)), false, 'centripetal').getPoints(M);
    const half = pts.map((p) => [Math.max(0, p.z), p.y]); for (const [z, y] of half) P.push(x, y, z); for (let k = M - 1; k >= 0; k--) P.push(x, half[k][1], -half[k][0]); }
  for (let i = 0; i < N; i++) for (let j = 0; j < W - 1; j++) { const a = i * W + j, b = a + 1, c = a + W, e = c + 1; I.push(a, c, b, b, c, e); }
  for (const [i, s] of [[0, 1], [N, -1]]) { let cy = 0; for (let j = 0; j < W; j++) cy += P[(i * W + j) * 3 + 1] / W; const c = P.length / 3; P.push(i ? x1 + .004 : x0 - .004, cy, 0); for (let j = 0; j < W; j++) { const a = i * W + j, b = i * W + (j + 1) % W; s > 0 ? I.push(c, a, b) : I.push(c, b, a); } }
  const g = new T.BufferGeometry(); g.setAttribute('position', new T.Float32BufferAttribute(P, 3)); g.setIndex(I); g.computeVertexNormals(); return g; }
const lower = ([hw, yb, ym, ys, hs, yt]) => [[0, yb], [hw * .8, yb], [hw * .95, yb + .07], [hw, ym], [hw * .985, ym + (ys - ym) * .6], [hs + (hw - hs) * .45, ys - .012], [hs, ys + (yt - ys) * .1], [hs * .5, ys + (yt - ys) * .8], [0, yt]];
const cabin = (yb) => ([yt, hb, ht]) => { const h = yt - yb; return [[0, yb - .1], [hb, yb - .1], [hb, yb], [hb + (ht - hb) * .55, yb + h * .55], [ht, yb + h * .88], [ht * .82, yt - h * .035], [ht * .45, yt - h * .008], [0, yt]]; };

const PX = 1000;
function canvas(w, h) { const c = document.createElement('canvas'); c.width = w; c.height = h; const g = c.getContext('2d'); g.lineJoin = g.lineCap = 'round'; return g; }
// Três vistas desenhadas à mão (traseira, lado e cima), coladas na lataria. A segunda folha é a luz própria.
function sheet(w, h, ox, oy, draw) { const a = canvas(w, h), e = canvas(w, h); e.fillStyle = '#000'; e.fillRect(0, 0, w, h); for (const g of [a, e]) { g.setTransform(PX, 0, 0, -PX, ox * PX, oy * PX); } draw(a, e); return [a, e].map((g) => { const t = new T.CanvasTexture(g.canvas); t.anisotropy = 16; t.colorSpace = T.NoColorSpace; return t; }); }
export const poly = (g, p, r = 0) => { g.beginPath(); const n = p.length; if (!r) { p.forEach(([x, y], i) => i ? g.lineTo(x, y) : g.moveTo(x, y)); } else { const m = (a, b) => [(a[0] + b[0]) / 2, (a[1] + b[1]) / 2]; g.moveTo(...m(p[n - 1], p[0])); p.forEach((q, i) => g.arcTo(...q, ...m(q, p[(i + 1) % n]), r)); } g.closePath(); };
const line = (g, p, w = .008, c = '#090b1c') => { g.strokeStyle = c; g.lineWidth = w; g.beginPath(); p.forEach(([x, y], i) => i ? g.lineTo(x, y) : g.moveTo(x, y)); g.stroke(); };
const fill = (g, p, r, c, w = .009) => { poly(g, p, r); g.fillStyle = c; g.fill(); if (w) { g.strokeStyle = '#090b1c'; g.lineWidth = w; g.stroke(); } };
const box = (x0, y0, x1, y1) => [[x0, y0], [x1, y0], [x1, y1], [x0, y1]];
const text = (g, s, x, y, h, c, font = '700') => { g.save(); g.translate(x, y); g.scale(1 / PX, -1 / PX); g.font = `${font} ${h * PX}px "DejaVu Sans Condensed","Liberation Sans Narrow",sans-serif`; g.textAlign = 'center'; g.textBaseline = 'middle'; g.fillStyle = c; g.fillText(s, 0, 0); g.restore(); };
const mirror = (f) => { f(1); f(-1); };
const GLASS = '#18264a', REF = '#3f6390', REF2 = '#86abc9';
function glass(g, p, r, streaks) { g.save(); poly(g, p, r); g.fillStyle = GLASS; g.fill(); g.clip(); streaks.forEach(([x, w, c]) => { g.fillStyle = c; g.beginPath(); g.moveTo(x, 0); g.lineTo(x + w, 0); g.lineTo(x + w + .9, 2); g.lineTo(x + .9, 2); g.fill(); }); g.restore(); poly(g, p, r); g.strokeStyle = '#090b1c'; g.lineWidth = .018; g.stroke(); }
const plate = (g, y, s) => { fill(g, box(-.2, y - .065, .2, y + .065), .01, '#c9ced2', .008); text(g, s, 0, y - .008, .085, '#1a1c28'); };
const arch = (g, x, y, r) => { g.fillStyle = '#05060f'; g.beginPath(); g.arc(x, y, r, 0, 7); g.fill(); };

const PUMA = {
  paint: ['#f2b01e', '#ffd95a', '#a8562c'], wheels: [1.08, -1.07, .285, .70, .19],
  low: loft([[-1.985, .56, .36, .50, .64, .46, .66], [-1.94, .69, .30, .50, .69, .56, .72], [-1.72, .765, .24, .50, .765, .62, .795], [-1.25, .80, .2, .5, .84, .64, .86], [-.7, .78, .18, .48, .80, .68, .84], [0, .765, .17, .48, .76, .68, .80], [.7, .775, .17, .48, .775, .64, .785], [1.1, .79, .18, .47, .80, .6, .75], [1.5, .75, .2, .45, .715, .56, .655], [1.8, .66, .25, .43, .58, .48, .545], [1.97, .46, .33, .42, .48, .32, .47]], lower),
  top: loft([[.76, .775, .62, .55], [.45, .965, .65, .52], [.12, 1.125, .67, .49], [-.15, 1.16, .675, .485], [-.5, 1.135, .67, .48], [-.9, 1.05, .65, .47], [-1.3, .925, .6, .45], [-1.64, .79, .54, .42]], cabin(.74)),
  rear(g, e) {
    glass(g, [[-.43, .90], [.43, .90], [.37, 1.085], [-.37, 1.085]], .04, [[-.9, .1, REF], [-.74, .035, REF2], [-.42, .05, REF]]);
    line(g, [[-.5, .705], [-.5, .83], [-.44, .872], [.44, .872], [.5, .83], [.5, .705]], .008);
    mirror((s) => { for (let k = 0; k < 5; k++) line(g, [[s * .1, .742 + k * .024], [s * .4, .742 + k * .024]], .012, '#0c0e1e'); });
    fill(g, box(-.64, .475, .64, .635), .05, '#14172c', .01);
    mirror((s) => { const L = (a, b, c, l) => { fill(g, box(s * a, .5, s * b, .612), .02, c, .006); if (l) { poly(e, box(s * (a + .012), .512, s * (b - .012), .6), .02); e.fillStyle = l; e.fill(); } }; L(.27, .48, '#ff2a1c', '#ff1a10'); L(.48, .6, '#ff8a1e', '#5a2400'); });
    plate(g, .557, 'PTD-0109'); text(g, 'PUMA', 0, .676, .04, '#090b1c');
    mirror((s) => fill(g, box(s * .24, .375, s * .67, .425), .02, '#aebfd0', .008)); line(g, [[-.6, .33], [.6, .33]], .03, '#1a1c2e');
  },
  side(g) { arch(g, 1.08, .30, .335); arch(g, -1.07, .30, .335);
    glass(g, [[.5, .815], [-.5, .84], [-.56, 1.055], [-.1, 1.10], [.12, 1.07]], .03, [[-.75, .1, REF], [-.6, .03, REF2]]); line(g, [[.24, .82], [.16, 1.05]], .014);
    for (let k = 0; k < 4; k++) fill(g, [[-.68 - k * .095, .85], [-.735 - k * .095, .85], [-.79 - k * .09, .99 - k * .026], [-.735 - k * .09, .995 - k * .026]], .008, '#0a0c1a', .004);
    line(g, [[.56, .8], [.6, .5], [.5, .24], [-.52, .24], [-.6, .5], [-.52, .83]], .008); line(g, [[1.9, .5], [1.4, .47], [-1.4, .47], [-1.95, .52]], .007, '#a3661c'); line(g, [[.74, .215], [-.74, .215]], .05, '#161828'); fill(g, box(-.42, .66, -.3, .685), .01, '#aebfd0', .006); },
  lid(g) { glass(g, [[.70, -.56], [.70, .56], [.2, .45], [.2, -.45]], .05, []); mirror((s) => line(g, [[1.85, s * .36], [.78, s * .5]], .008)); line(g, [[.78, -.5], [.78, .5]], .008); },
  lamps: [[-1.975, .556, .40], [-1.975, .556, -.40]], pipes: [[-1.97, .27, .07], [-1.97, .27, -.07]], front: [[1.78, .56, .5], [1.78, .56, -.5]],
};
const CORSA = {
  paint: ['#dfe6ee', '#ffffff', '#8296c4'], wheels: [1.22, -1.22, .295, .725, .19],
  low: loft([[-1.875, .58, .31, .5, .76, .5, .78], [-1.845, .73, .26, .52, .88, .62, .9], [-1.74, .79, .22, .55, .945, .7, .955], [-1.2, .81, .2, .55, .945, .72, .965], [0, .80, .19, .55, .93, .72, .955], [.8, .80, .19, .54, .91, .70, .95], [1.2, .79, .2, .53, .855, .66, .885], [1.6, .74, .22, .5, .73, .6, .765], [1.82, .6, .27, .46, .6, .46, .62], [1.87, .48, .32, .44, .53, .36, .55]], lower),
  top: loft([[1.0, .945, .69, .62], [.55, 1.215, .70, .57], [.2, 1.375, .71, .55], [-.3, 1.425, .715, .55], [-.9, 1.41, .71, .545], [-1.28, 1.365, .70, .535], [-1.52, 1.19, .69, .56], [-1.78, .955, .68, .6]], cabin(.90)),
  rear(g, e) {
    glass(g, [[-.54, 1.005], [.54, 1.005], [.47, 1.315], [-.47, 1.315]], .09, [[-1.0, .13, REF], [-.82, .04, REF2], [-.5, .07, REF]]); mirror((s) => { g.fillStyle = '#0d1630'; g.beginPath(); g.ellipse(s * .27, 1.06, .1, .1, 0, 0, 7); g.fill(); });
    line(g, [[0, 1.0], [.17, 1.07]], .014); line(g, [[-.5, .64], [-.5, .95], [-.58, 1.0]], .008); line(g, [[.5, .64], [.5, .95], [.58, 1.0]], .008); line(g, [[-.74, .635], [.74, .635]], .011);
    mirror((s) => { const p = [[s * .52, .7], [s * .745, .7], [s * .76, .93], [s * .535, .945]]; fill(g, p, .035, '#ff2a1c', .012); g.save(); poly(g, p, .035); g.clip(); g.fillStyle = '#ffa033'; g.fillRect(s > 0 ? .5 : -.8, .7, .3, .06); g.fillStyle = '#e8eef4'; g.fillRect(s > 0 ? .5 : -.62, .76, .12, .045); g.restore(); line(g, [[s * .525, .76], [s * .75, .76]], .006); poly(e, [[s * .54, .815], [s * .735, .815], [s * .745, .92], [s * .55, .93]], .03); e.fillStyle = '#ff1a10'; e.fill(); });
    fill(g, box(-.27, .7, .27, .875), .03, '#aab6cf', .007); plate(g, .785, 'GRD-1996'); text(g, 'CORSA', -.36, .915, .034, '#1c2240');
    line(g, [[-.74, .5], [.74, .5]], .035, '#1b1f36'); line(g, [[-.6, .31], [.6, .31]], .05, '#1b1f36');
  },
  side(g, e) { arch(g, 1.22, .305, .345); arch(g, -1.22, .305, .345);
    glass(g, [[.64, .965], [-.28, .985], [-.28, 1.335], [.12, 1.315]], .03, [[-.55, .12, REF], [-.38, .04, REF2]]); glass(g, [[-.36, .985], [-1.3, 1.005], [-1.12, 1.3], [-.36, 1.335]], .04, [[-1.5, .1, REF], [-1.36, .03, REF2]]);
    line(g, [[.74, .93], [.78, .5], [.68, .25], [-.32, .25], [-.34, .97]], .008); line(g, [[1.8, .5], [-1.84, .5]], .03, '#1b1f36'); line(g, [[.85, .225], [-.86, .225]], .05, '#1b1f36'); fill(g, box(-.26, .83, -.13, .86), .01, '#9fadc8', .006);
    fill(g, [[-1.87, .7], [-1.73, .7], [-1.72, .93], [-1.87, .93]], .02, '#ff2a1c', .01); poly(e, [[-1.87, .815], [-1.75, .815], [-1.74, .92], [-1.87, .92]], .02); e.fillStyle = '#ff1a10'; e.fill(); },
  lid(g) { glass(g, [[.94, -.62], [.94, .62], [.3, .51], [.3, -.51]], .05, []); mirror((s) => line(g, [[1.72, s * .5], [1.0, s * .6]], .008)); line(g, [[1.0, -.6], [1.0, .6]], .008); },
  lamps: [[-1.83, .865, .66], [-1.83, .865, -.66]], pipes: [[-1.87, .27, .42]], front: [[1.72, .62, .55], [1.72, .62, -.55]],
};
const V = `varying vec3 vP,vN,vW;varying vec3 vO;void main(){vO=position;vN=normal;vec4 w=modelMatrix*vec4(position,1.);vP=w.xyz;vW=normalize(mat3(modelMatrix)*normal);gl_Position=projectionMatrix*viewMatrix*w;}`;
const F = `precision highp float;varying vec3 vP,vN,vW,vO;uniform sampler2D aR,eR,aS,eS,aT;uniform vec3 c0,c1,c2,moon;uniform float art,brake;
float st(float e,float x){float w=fwidth(x)*.8+1e-4;return smoothstep(e-w,e+w,x);}
void main(){vec3 n=normalize(vW),o=normalize(vN),v=normalize(cameraPosition-vP);float d=dot(n,moon);
 vec3 c=mix(c2,c0,st(.02,d+n.y*.16));c=mix(c,c1,st(.74,d));vec4 a=vec4(0.);vec3 e=vec3(0.);
 if(art>.5){vec2 uR=vec2((vO.z+.9)/1.8,(vO.y-.1)/1.4),uS=vec2((vO.x+2.1)/4.2,(vO.y-.1)/1.4),uT=vec2((vO.x+2.1)/4.2,(vO.z+.9)/1.8);
  vec4 r=texture2D(aR,uR),s=texture2D(aS,uS),t=texture2D(aT,uT);bool back=vO.x<0.&&o.x<-.16&&abs(o.z)<.93;
  if(back&&r.a>.02){a=r;e=texture2D(eR,uR).rgb;}else if(abs(o.z)>.5){a=s;e=texture2D(eS,uS).rgb;}else if(o.y>.3&&vO.x>0.){a=t;}}
 vec3 k=a.rgb/max(a.a,.001);float lit=mix(.62,1.,st(.02,d+n.y*.16));c=mix(c,k*mix(lit,1.,step(.3,dot(e,vec3(1.)))),a.a);
 float h=dot(reflect(-moon,n),v);c=mix(c,vec3(.97,.98,1.),st(.965,h)*(1.-a.a*.55));
 float rim=st(.80,1.-max(dot(n,v),0.))*st(.1,n.y);c=mix(c,vec3(.55,.72,.95),rim*.6*(1.-a.a));
 c+=e*brake;gl_FragColor=vec4(c,1.);}`;
export const moonDir = { value: new T.Vector3(.3, .7, -.5).normalize() };
const lin = (h) => { const c = new T.Color(); c.setStyle(h, T.LinearSRGBColorSpace); return c; };
export function outline(geo, px = 2.2, col = INK) { return new T.Mesh(geo, new T.ShaderMaterial({ side: T.BackSide, uniforms: { px: { value: px }, c: { value: col } }, vertexShader: `uniform float px;void main(){vec4 p=projectionMatrix*modelViewMatrix*vec4(position,1.);vec3 n=normalize(mat3(projectionMatrix)*(normalMatrix*normal));p.xy+=normalize(n.xy+1e-5)*px/vec2(600.,360.)*p.w*clamp(9./p.w,.35,1.3);gl_Position=p;}`, fragmentShader: `uniform vec3 c;void main(){gl_FragColor=vec4(c,1.);}` })); }
function flat(c) { return new T.MeshBasicMaterial({ color: new T.Color(c) }); }
function wheel(r, w, kind) {
  const g = new T.Group(), ty = new T.CylinderGeometry(r, r, w, 40); ty.rotateX(Math.PI / 2); g.add(new T.Mesh(ty, flat('#11131f')), outline(ty));
  const c = canvas(512, 512), R = 256; c.translate(R, R); const disk = (q, f) => { c.fillStyle = f; c.beginPath(); c.arc(0, 0, q * R, 0, 7); c.fill(); }; disk(1, '#11131f'); disk(.73, '#090b1c'); disk(.69, '#8492ad'); disk(.6, '#12152a');
  const n = kind ? 5 : 8; for (let k = 0; k < n; k++) { c.save(); c.rotate(k * 2 * Math.PI / n); c.fillStyle = '#c6d2e2'; c.strokeStyle = '#090b1c'; c.lineWidth = 7; const a = kind ? 34 : 17; c.beginPath(); c.moveTo(-a, -20); c.lineTo(-a * (kind ? .8 : 1.3), -R * .64); c.lineTo(a * (kind ? .8 : 1.3), -R * .64); c.lineTo(a, -20); c.fill(); c.stroke(); c.restore(); } disk(.16, '#8492ad');
  const t = new T.CanvasTexture(c.canvas); t.colorSpace = T.NoColorSpace; for (const s of [1, -1]) { const m = new T.Mesh(new T.CircleGeometry(r * .98, 40), new T.MeshBasicMaterial({ map: t })); m.position.z = s * (w / 2 + .002); if (s < 0) m.rotation.y = Math.PI; g.add(m); } return g; }
export function car(which) {
  const D = which === 'puma' ? PUMA : CORSA, g = new T.Group(), body = new T.Group(); g.add(body);
  const [aR, eR] = sheet(1800, 1400, .9, 1.5, D.rear), [aS, eS] = sheet(4200, 1400, 2.1, 1.5, D.side), [aT] = sheet(4200, 1800, 2.1, .9, D.lid);
  const u = { aR: { value: aR }, eR: { value: eR }, aS: { value: aS }, eS: { value: eS }, aT: { value: aT }, c0: { value: lin(D.paint[0]) }, c1: { value: lin(D.paint[1]) }, c2: { value: lin(D.paint[2]) }, moon: moonDir, art: { value: 1 }, brake: { value: 1.2 } };
  const mat = new T.ShaderMaterial({ uniforms: u, vertexShader: V, fragmentShader: F, side: T.DoubleSide }), plain = new T.ShaderMaterial({ uniforms: { ...u, art: { value: 0 } }, vertexShader: V, fragmentShader: F });
  for (const q of [D.low, D.top]) body.add(new T.Mesh(q, mat), outline(q));
  for (const p of D.pipes) { const q = new T.CylinderGeometry(.036, .036, .14, 16); q.rotateZ(Math.PI / 2); q.translate(...p); body.add(new T.Mesh(q, flat('#9fb0c6')), outline(q)); const h = new T.CircleGeometry(.027, 16); h.rotateY(-Math.PI / 2); h.translate(p[0] - .073, p[1], p[2]); body.add(new T.Mesh(h, flat('#05060c'))); }
  if (which === 'corsa') { const s = new T.Shape(); s.moveTo(-1.53, 1.335); s.lineTo(-1.18, 1.40); s.lineTo(-1.16, 1.375); s.lineTo(-1.5, 1.30); s.closePath(); const q = new T.ExtrudeGeometry(s, { depth: 1.06, bevelEnabled: true, bevelSize: .012, bevelThickness: .02, bevelSegments: 2 }); q.translate(0, 0, -.53); body.add(new T.Mesh(q, plain), outline(q)); const l = new T.BoxGeometry(.01, .022, .3); l.translate(-1.545, 1.318, 0); body.add(new T.Mesh(l, new T.MeshBasicMaterial({ color: new T.Color(2, .3, .2) }))); }
  for (const s of [1, -1]) { const m = new T.SphereGeometry(.075, 20, 12); m.scale(.8, .62, 1.15); m.translate(which === 'corsa' ? .6 : .42, which === 'corsa' ? 1.0 : .86, s * (which === 'corsa' ? .83 : .78)); body.add(new T.Mesh(m, plain), outline(m)); }
  const [fx, rx, r, tz, tw] = D.wheels, W = []; for (const [x, f] of [[fx, 1], [rx, 0]]) for (const s of [1, -1]) { const st = new T.Group(), w = wheel(r, tw, which === 'corsa'); st.position.set(x, r, s * (tz - (f ? .005 : 0))); st.add(w); g.add(st); W.push({ st, w, f }); }
  return { g, body, W, D, u };
}
