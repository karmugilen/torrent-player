// Draws the title, hero-dark.svg and hero-light.svg, with ascii.rest (MIT).
// Run in an empty folder: npm i ascii.rest@0.4.0, copy this file there, then
//   node banner.mjs PATH/TO/docs/images/readme
import { writeFileSync } from "node:fs";
import { bannerSvg } from "ascii.rest/svg";

for (const dark of [true, false]) {
  const svg = bannerSvg("torrent player", { color: dark ? ["#6f97cf", "#eef3f7"] : ["#1f3b66", "#6f97cf"], tagline: "press play. it's already streaming.", dark });
  writeFileSync(`${process.argv[2]}/hero-${dark ? "dark" : "light"}.svg`, svg);
}
