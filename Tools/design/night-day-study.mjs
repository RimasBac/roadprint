#!/usr/bin/env node
// Design review only. Render the same public I-80 fixture as a night and a day print.
// Uses bundled fixtures and writes only to Design/cards/night-day. See its README.
import { readFileSync, mkdirSync, writeFileSync } from 'node:fs';
import { fileURLToPath } from 'node:url';
import { strict as assert } from 'node:assert';
import { Resvg } from '@resvg/resvg-js';
import { loadFont } from './ttf.mjs';

const root = new URL('../../', import.meta.url);
const read = file => readFileSync(new URL(file, root));
const out = new URL('Design/cards/night-day/', root);
const tokens = JSON.parse(read('Design/tokens.json'));
const fontNames = ['Inter/Inter-700', 'BarlowCondensed/BarlowCondensed-700'];
const fontFiles = fontNames.map(name => fileURLToPath(new URL('App/Resources/Fonts/' + name + '.ttf', root)));
const [inter, barlow] = fontFiles.map(path => loadFont(path));
const mark = read('App/Assets.xcassets/BrandMark.imageset/BrandMark.png').toString('base64');
const shield = read('Design/road-signs/usInterstate.svg').toString().replace(/^.*?<svg[^>]*>/s, '').replace(/<\/svg>\s*$/, '');
const svg = (width, height, body) => `<svg xmlns="http://www.w3.org/2000/svg" xmlns:xlink="http://www.w3.org/1999/xlink" width="${width}" height="${height}">${body}</svg>`;
const line = (d, stroke, w, rest = '') => `<path d="${d}" stroke="${stroke}" stroke-width="${w}" fill="none" stroke-linecap="round" stroke-linejoin="round" ${rest}/>`;
const shape = (d, fill, opacity = 1) => `<path d="${d}" fill="${fill}" opacity="${opacity}" fill-rule="evenodd"/>`;
const circle = (x, y, r, fill, stroke, w) => `<circle cx="${x}" cy="${y}" r="${r}" fill="${fill}" stroke="${stroke}" stroke-width="${w}"/>`;
const path = points => 'M' + points.map(p => p.x * 3 + ',' + p.y * 3).join('L');
const num = n => new Intl.NumberFormat('en-US').format(n);

function text(value, x, y, size, color, track = 0, anchor = 'start', condensed = false) {
  const font = condensed ? barlow : inter;
  const width = font.measure(value) * size / font.unitsPerEm + track * (value.length - 1);
  const left = x - width * ({start: 0, middle: 0.5, end: 1})[anchor];
  assert(left >= 72 && left + width <= 1008 && y <= 1595 && y - size * 0.75 >= 220, 'Outside Story area: ' + value);
  return `<text x="${x}" y="${y}" fill="${color}" font-family="${condensed ? 'Barlow Condensed' : 'Inter'}" font-stretch="${condensed ? 'condensed' : 'normal'}" font-size="${size}" letter-spacing="${track}" font-weight="700" text-anchor="${anchor}">${value}</text>`;
}

function defs(c, night) {
  return `<defs>
    <linearGradient id="sky" x2="0" y2="1">
      <stop stop-color="#0b1019"/><stop offset=".35" stop-color="#1b2535"/><stop offset=".55" stop-color="#10151f"/><stop offset="1" stop-color="#0b0f17"/>
    </linearGradient>
    <linearGradient id="fade" x2="0" y2="1">
      <stop offset=".13" stop-color="#fff" stop-opacity="0"/><stop offset=".38" stop-color="#fff"/><stop offset=".68" stop-color="#fff"/><stop offset="1" stop-color="#fff" stop-opacity="0"/>
    </linearGradient>
    <mask id="vignette" maskUnits="userSpaceOnUse" x="0" y="0" width="1080" height="980"><rect width="1080" height="980" fill="url(#fade)"/></mask>
    <pattern id="water" width="12" height="12" patternUnits="userSpaceOnUse">
      <rect width="12" height="12" fill="#cadbda"/><path d="M0 6H12" stroke="#69858e" stroke-width="1" opacity=".48"/>
    </pattern>
    <radialGradient id="wash">
      <stop offset=".58" stop-color="#f2e3c9"/><stop offset="1" stop-color="#f2e3c9" stop-opacity="0"/>
    </radialGradient>
    <pattern id="etch" width="9" height="9" patternUnits="userSpaceOnUse" patternTransform="rotate(32)">
      <path d="M4 0V8" stroke="${c.edge}" stroke-width="2" opacity=".32"/>
    </pattern>
    <linearGradient id="ridge" x2="0" y2="1">
      <stop stop-color="${c.accent}" stop-opacity="${night ? 0.43 : 0.12}"/>
      <stop offset=".44" stop-color="${c.accent}" stop-opacity="${night ? 0.085 : 0.03}"/>
      <stop offset="1" stop-color="${c.accent}" stop-opacity="0"/>
    </linearGradient>
    <clipPath id="window"><rect width="1080" height="${night ? 985 : 595}" y="${night ? 0 : 454}"/></clipPath>
    <filter id="bloom" x="-60%" y="-85%" width="220%" height="270%"><feGaussianBlur stdDeviation="26"/></filter>
    <filter id="focus" x="-60%" y="-85%" width="220%" height="270%"><feGaussianBlur stdDeviation="6"/></filter>
  </defs>`;
}

function heading(card, c, night) {
  const [a, b] = card.printTitle.map(s => s.toUpperCase());
  const {year, month, day} = card.day;
  const date = new Date(Date.UTC(year, month - 1, day)).toLocaleDateString('en-US', {
    weekday: 'long', month: 'long', year: 'numeric', day: 'numeric', timeZone: 'UTC'
  }).toUpperCase();
  const size = night ? 88 : 96, y = night ? 336 : 363;
  const arrowX = 72 + barlow.measure(a) * size / barlow.unitsPerEm + 26;
  return text(date, 75, 247, 24, night ? c.accent : c.secondary, 4)
    + text(a, 72, y, size, c.ink, 0, 'start', true)
    + line(`M${arrowX} ${y - size * 0.35}h62m-20 -19l20 19 -20 19`, c.edge, 7)
    + text(b, arrowX + 88, y, size, c.ink, 0, 'start', true)
    + `<g transform="translate(890 ${night ? 220 : 249}) scale(1.82)">${shield}
         <text x="32" y="46.5" text-anchor="middle" fill="white" font-family="Barlow Condensed" font-weight="700" font-stretch="condensed" font-size="28.57">${card.mainRoad.ref}</text>
       </g>`;
}

function atlasFurniture(scene, c) {
  // The key measures the map's own projection at its centre. No route length is inferred.
  const length = 100 * 1609.344 * scene.pointsPerMeter * 3;
  let grid = line('M0 454H1080M0 1049H1080', c.ink, 2);
  for (let i = 0; i < 4; i++) {
    grid += text('ABCD'[i], 135 + i * 270, 429, 22, c.secondary, 1, 'middle');
    if (i) grid += line(`M${i * 270} 455v593`, c.secondary, 1.5, 'opacity=".33" stroke-dasharray="3 7"');
  }
  for (let i = 1; i < 3; i++) grid += line(`M0 ${454 + i * 595 / 3}h1080`, c.secondary, 1.5, 'opacity=".33" stroke-dasharray="3 7"');
  for (let i = 0; i < 80; i++) {
    const h = i % 5 === 0 ? 13 : 6;
    grid += line(`M${i * 13.5} 454v${h}M${i * 13.5} 1049v-${h}`, c.secondary, 1.2);
  }
  return grid + line(`M${1006 - length} 998h${length}m0 -6v12m-${length} 0v-12`, c.ink, 3)
    + line(`M${1006 - length} 998h${length / 2}`, c.ink, 8)
    + text('100 MI', 1006, 978, 21, c.ink, 2, 'end');
}

function map(card, c, night) {
  const scene = card.scene, dy = night ? 140 : 368;
  const base = scene.outlines.map(o => {
    const rings = o.rings.map(r => path(r) + 'Z').join('');
    const crossed = card.crossedCodes.includes(o.place.code);
    const land = o.kind === 'country' ? shape(rings, night ? '#192131' : '#f1ead8') : '';
    const tint = crossed ? shape(rings, night ? '#567699' : c.accent, night ? 0.12 : 0.065) : '';
    return land + tint + line(rings, night ? '#6e819b' : '#948972', o.kind === 'country' ? 3 : 1.8, 'opacity=".53"');
  }).join('');
  const back = `<g clip-path="url(#window)" ${night ? 'mask="url(#vignette)"' : ''}>
    <rect width="1080" height="1080" fill="${night ? '#0a101a' : 'url(#water)'}"/>
    <g transform="translate(0 ${dy})">${base}</g></g>`;
  const route = scene.routes.map(r => {
    const d = path(r.points);
    if (r.kind === 'gap') return line(d, c.edge, 6, 'stroke-dasharray="1 19"');
    return night
      ? line(d, '#f6861a', 39, 'opacity=".63" filter="url(#bloom)"')
        + line(d, c.accent, 16, 'opacity=".78" filter="url(#focus)"')
        + line(d, c.accent, 10) + line(d, '#ffe4a6', 4)
      : line(d, '#fffaf0', 23) + line(d, c.edge, 14) + line(d, c.accent, 8);
  }).join('');
  const area = ({center, radius}, label, start) => {
    const tip = start ? scene.routes[0].points[0] : scene.routes.at(-1).points.at(-1);
    const x = center.x * 3, y = center.y * 3 + dy;
    assert(Math.hypot(x - tip.x * 3, y - (tip.y * 3 + dy)) <= radius * 3);
    const wash = !night && !start ? `<ellipse cx="205" cy="${y + 55}" rx="213" ry="31" fill="url(#wash)"/>` : '';
    return wash + circle(x, y, radius * 3, 'none', c.edge, 3)
      + text(label.toUpperCase(), start ? 1004 : 82, y + (start ? -53 : 63), 23, c.ink, 1.65, start ? 'end' : 'start');
  };
  const sx = scene.summit.position.x * 3, sy = scene.summit.position.y * 3;
  // The label anchors below are specific to this one route and kept clear of the rings.
  const codes = [['CA', 138, 402], ['NV', 600, 427], ['UT', 883, 427]];
  const labels = codes.map(([code, x, y]) =>
    text(code, x, dy + y + (night ? 131 : 0), 33, c.secondary, 10, 'middle')).join('');
  return back + (night ? '' : atlasFurniture(scene, c))
    + `<g transform="translate(0 ${dy})">${route}</g>`
    + area(scene.startArea, card.startLabel, true) + area(scene.endArea, card.endLabel, false)
    + shape(`M${sx} ${dy + sy - 16}l17 30h-34Z`, c.ink)
    + text(card.summitName, sx + 44, dy + sy + 43, 26, c.ink)
    + labels;
}

function numbers(card, c, night) {
  const top = night ? 983 : 1108, h = night ? 218 : 188;
  const minutes = Math.floor(card.movingSeconds / 60);
  const values = [['MOVING TIME', Math.floor(minutes / 60) + 'h ' + minutes % 60 + 'm'],
                  ['HIGHEST POINT', num(card.summitAltitude) + ' ft']];
  const size = h / 0.7;
  const unitX = 72 + barlow.measure(String(card.distance)) * size / barlow.unitsPerEm + 12;
  return text(String(card.distance), 72, top + h, size, c.ink, 0, 'start', true)
    + text(card.unit.toUpperCase(), unitX, top + h, 66, c.edge, 1, 'start', true)
    + line(`M732 ${top}v${h}`, c.secondary, 1.5, 'opacity=".48"')
    + values.map(([label, value], i) => {
      const y = top + (h / 2 + 9) * i;
      return text(label, 1006, y + 20, 22, c.secondary, 3, 'end')
        + text(value, 1006, y + h / 2 - 9, night ? 75 : 65, c.ink, 0, 'end', true);
    }).join('');
}

function profile(card, c, night) {
  const y = night ? 1498 : 1500, h = night ? 190 : 130;
  const point = p => [p.x * 1080, y - p.y * h];
  const [x, peak] = point(card.elevation.summit);
  const layers = card.elevation.series.map(series => {
    const top = 'M' + series.map(point).join('L');
    const area = top + `L${point(series.at(-1))[0]} 1920H${point(series[0])[0]}Z`;
    return shape(area, 'url(#ridge)') + (night ? '' : shape(area, 'url(#etch)', 0.48))
      + line(top, c.edge, night ? 4 : 3.5);
  }).join('');
  return layers + circle(x, peak, 9, c.edge, night ? '#0b1019' : '#fffaf0', 4)
    + `<clipPath id="mark"><rect x="393" y="1526" width="58" height="58" rx="14"/></clipPath>
       <image clip-path="url(#mark)" x="393" y="1526" width="58" height="58" xlink:href="data:image/png;base64,${mark}"/>`
    + text('ROADPRINT', 472, 1566, 26, c.ink, 6);
}

function study(name) {
  const card = JSON.parse(read('android/contract/fixtures/shareCard.' + name + '.json'));
  assert.equal(card.mainRoadName, 'I-80');
  assert.equal(card.unit, 'miles');
  const night = name === 'nightHighway', palette = night ? tokens.color : tokens.colorDay;
  const c = { ink: palette.text.$value, secondary: palette.textSecondary.$value,
    accent: palette.route.$value, edge: palette.accentText.$value };
  const body = defs(c, night)
    + `<rect width="1080" height="1920" fill="${night ? 'url(#sky)' : '#fbf6e8'}"/>`
    + map(card, c, night) + heading(card, c, night) + numbers(card, c, night) + profile(card, c, night);
  return svg(1080, 1920, body);
}

// A transparent Print option uses the existing photo-overlay geometry, including the
// profile's original direction. Only the comparison sheet includes the sample photos.
function overlay(night) {
  const {art, colors} = JSON.parse(read('android/contract/fixtures/printLayout.light.json'));
  const card = JSON.parse(read('android/contract/fixtures/shareCard.print.json'));
  const ink = night ? colors : Object.fromEntries(
    Object.entries(tokens.print.inkDark.color).map(([key, token]) => [key, token.$value]));
  const c = { ink: ink.text, secondary: ink.muted, accent: ink.route, edge: ink.accent };
  const [route, profile] = art.filter(a => a.type === 'stroke' && a.paint === 'route');
  const flat = run => 'M' + run.join(' ');
  const casing = night ? colors.ink : ink.casing;
  const glow = night ? route.runs.map(r => line(flat(r), ink.route, 33,
    'opacity=".55" filter="url(#bloom)"')).join('') : '';
  // Inset the profile and its marker together so round stroke caps fit the side margins.
  const inset = x => 80 + (x - 72) * 920 / 936;
  const trace = [route, profile].map(a => a.runs.map(run => {
    const d = flat(a === profile ? run.map((v, i) => i % 2 === 0 ? inset(v) : v) : run);
    return line(d, casing, a.width + (night ? 5 : 6), night ? 'opacity=".6"' : 'opacity=".8"')
      + line(d, ink.route, a.width);
  }).join('')).join('');
  const rings = art.filter(a => a.type === 'strokeCircle').map(a =>
    circle(a.x, a.y, a.radius, 'none', c.edge, a.width + 1)).join('');
  const dots = art.filter(a => a.type === 'dot').map((a, i) =>
    circle(i === 1 ? inset(a.x) : a.x, a.y, a.radius, c.ink, night ? colors.ink : ink.halo, 4)).join('');
  const labels = art.filter(a => a.type === 'text' && a.string.endsWith(' AREA')).map(a =>
    text(a.string, a.anchor === 'middle' ? 1004 : a.x, a.baseline, 24, c.ink, 2,
      a.anchor === 'middle' ? 'end' : 'start')).join('');
  const peak = art.find(a => a.type === 'text' && a.string.startsWith('HIGHEST POINT'));
  const small = labels + text(card.summitName.toUpperCase(), peak.x, peak.baseline, 22, c.ink, 3)
    + text('ROADPRINT', 540, 1565, 28, c.ink, 9, 'middle');
  const large = heading(card, c, night) + `<g transform="translate(0 ${night ? 215 : 100})">${numbers(card, c, night)}</g>`;
  // Keep the keyline under small labels. Give the larger type a softer shadow.
  const halo = night ? colors.ink : ink.halo;
  const shadow = (name, blur, offset, strength) => `<filter id="${name}" x="-40%" y="-30%" width="180%" height="160%" color-interpolation-filters="sRGB">
    <feGaussianBlur in="SourceAlpha" stdDeviation="${blur}" result="soft"/>
    <feOffset in="soft" dy="${offset}" result="shift"/>
    <feComponentTransfer in="shift" result="alpha"><feFuncA type="linear" slope="${strength}"/></feComponentTransfer>
    <feFlood flood-color="${halo}"/><feComposite in2="alpha" operator="in"/>
    <feMerge><feMergeNode/><feMergeNode in="SourceGraphic"/></feMerge></filter>`;
  return svg(1080, 1920, defs(c, night)
    + '<defs>' + shadow('smallInk', 3, 0, 2.7) + shadow('largeInk', night ? 10 : 5, night ? 4 : 0, 1.65) + '</defs>'
    + glow + trace + dots + `<g filter="url(#smallInk)">${small}${rings}</g><g filter="url(#largeInk)">${large}</g>`);
}

function render(source, width, transparent = false) {
  const r = new Resvg(source, { font: { fontFiles, loadSystemFonts: false }, fitTo: {mode: 'width', value: width} });
  const result = r.render();
  if (width === 1080) {
    assert.equal(result.height, 1920);
    const rgba = result.pixels;
    assert.equal(rgba[3], transparent ? 0 : 255);
    if (transparent) {
      // Exclude the soft edges of shadows. All solid overlay pixels must be Story-safe.
      for (let i = 3; i < rgba.length; i += 4) {
        if (rgba[i] < 250) continue;
        const x = (i >> 2) % 1080, y = Math.floor((i >> 2) / 1080);
        assert(x >= 72 && x < 1008 && y >= 220 && y < 1600, 'Overlay outside safe area at ' + [x, y]);
      }
    }
  }
  return result.asPng();
}

function pair(filename, samples) {
  const sheet = samples.map(([name, content, photo], i) => {
    const png = render(content, 1080, Boolean(photo));
    writeFileSync(new URL(name + '.png', out), png);
    const layer = (format, bytes) =>
      `<image x="${i * 421}" width="405" height="720" xlink:href="data:image/${format};base64,${bytes.toString('base64')}"/>`;
    return (photo ? layer('jpeg', read('App/Resources/ShareBackdrops/' + photo + '.jpg')) : '') + layer('png', png);
  }).join('');
  writeFileSync(new URL(filename + '.png', out), render(svg(826, 720, sheet), 826));
}
mkdirSync(out, {recursive: true});
pair('pair', ['nightHighway', 'roadAtlas'].map(name => [name, study(name)]));
pair('photo-pair', [['light-ink', overlay(true), 'night-sky'], ['dark-ink', overlay(false), 'bright-sky']]);
