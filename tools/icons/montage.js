// montage.js — рендер списка SVG в один PNG-лист (визуальная проверка качества).
// node montage.js out.png size color file1.svg file2.svg ...
const fs = require("fs");
const path = require("path");
const { Resvg } = require("@resvg/resvg-js");

const out = process.argv[2];
const size = parseInt(process.argv[3] || "96", 10);
const color = process.argv[4] || "black";
const files = process.argv.slice(5);
const cols = Math.ceil(Math.sqrt(files.length));
const rows = Math.ceil(files.length / cols);
const pad = 8;
const W = cols * (size + pad) + pad;
const H = rows * (size + pad) + pad;

let body = `<rect width="${W}" height="${H}" fill="white"/>`;
files.forEach((f, i) => {
  let svg = fs.readFileSync(f, "utf8").replace(/currentColor/g, color);
  // атрибуты presentation с корневого <svg> наследуются — сохраняем их на <g>
  const rootTag = (svg.match(/<svg[^>]*>/) || [""])[0];
  const inherit = ["fill", "stroke", "stroke-width", "stroke-linecap", "stroke-linejoin"]
    .map((a) => {
      const m = rootTag.match(new RegExp(`\\b${a}="([^"]*)"`));
      return m ? `${a}="${m[1].replace(/currentColor/g, color)}"` : "";
    })
    .filter(Boolean)
    .join(" ");
  const inner = svg.replace(/^[\s\S]*?<svg[^>]*>/, "").replace(/<\/svg>\s*$/, "");
  const vb = (svg.match(/viewBox="([^"]+)"/) || [, "0 0 24 24"])[1].split(/\s+/).map(Number);
  const sc = size / Math.max(vb[2], vb[3]);
  const cx = pad + (i % cols) * (size + pad);
  const cy = pad + Math.floor(i / cols) * (size + pad);
  body += `<g transform="translate(${cx},${cy}) scale(${sc}) translate(${-vb[0]},${-vb[1]})" ${inherit}>${inner}</g>`;
});
const sheet = `<svg xmlns="http://www.w3.org/2000/svg" width="${W}" height="${H}">${body}</svg>`;
const png = new Resvg(sheet, { fitTo: { mode: "width", value: W } }).render().asPng();
fs.writeFileSync(out, png);
console.log("wrote", out, W + "x" + H, files.length, "icons");
