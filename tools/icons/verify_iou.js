// verify_iou.js — пиксельная сверка исходного SVG ↔ VectorDrawable (пайплайн §4).
// VD оборачивается обратно в <svg> (pathData→d, fillType→fill-rule) и растеризуется
// тем же движком resvg. Метрика: IoU альфа-масок (alpha>127) на растере 512px + area-diff.
// Порог OK: IoU >= 0.90 (WARN 0.80). Выход: строка "имя IoU areaDiff PASS|FAIL".
// Использование: node verify_iou.js <оригинал.svg> <vd.xml> [порог]
const fs = require("fs");
const { Resvg } = require("@resvg/resvg-js");

const SIZE = 512;

function vdToSvg(xml) {
  const d = (xml.match(/android:pathData="([^"]*)"/) || [, ""])[1];
  const fill = (xml.match(/android:fillColor="([^"]*)"/) || [, "#FFFFFFFF"])[1];
  const evenOdd = /android:fillType="evenOdd"/.test(xml);
  const vw = (xml.match(/android:viewportWidth="([^"]*)"/) || [, "24"])[1];
  const vh = (xml.match(/android:viewportHeight="([^"]*)"/) || [, "24"])[1];
  return `<svg xmlns="http://www.w3.org/2000/svg" width="${vw}" height="${vh}" viewBox="0 0 ${vw} ${vh}">` +
    `<path d="${d}" fill="${fill}" fill-rule="${evenOdd ? "evenodd" : "nonzero"}"/></svg>`;
}

function alphaMask(svgText) {
  const png = new Resvg(svgText, {
    fitTo: { mode: "width", value: SIZE },
    background: "rgba(0,0,0,0)",
  }).render();
  const { width, height, pixels } = png; // RGBA premultiplied
  const mask = new Uint8Array(width * height);
  let n = 0;
  for (let i = 0; i < width * height; i++) {
    const a = pixels[i * 4 + 3];
    mask[i] = a > 127 ? 1 : 0;
    n += mask[i];
  }
  return { mask, count: n };
}

const [svgPath, vdPath, thrArg] = process.argv.slice(2);
const thr = parseFloat(thrArg || "0.90");
const orig = fs.readFileSync(svgPath, "utf8");
const vd = vdToSvg(fs.readFileSync(vdPath, "utf8"));
const A = alphaMask(orig);
const B = alphaMask(vd);
let inter = 0;
for (let i = 0; i < A.mask.length; i++) if (A.mask[i] && B.mask[i]) inter++;
const union = A.count + B.count - inter;
const iou = union ? inter / union : 0;
const areaDiff = Math.abs(A.count - B.count) / Math.max(A.count, B.count);
const name = require("path").basename(vdPath);
console.log(`${name} ${iou.toFixed(4)} ${areaDiff.toFixed(4)} ${iou >= thr ? "PASS" : "FAIL"}`);
process.exit(iou >= thr ? 0 : 1);
