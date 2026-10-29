// Surface and palette are independent: every texture uses the current theme tokens.
export const textures = [
  {
    id: "jelly",
    name: "Jelly",
    subtitle: "轻透 · 弹动",
    description: "透明键面，轻快回弹，让文字成为主角。",
    accentHint: "强调色融入文字与图标",
  },
  {
    id: "material",
    name: "Material",
    subtitle: "独立 · 层次",
    description: "独立按键与柔和阴影，清楚分明的触感。",
    accentHint: "强调色融入按键与文字",
  },
  {
    id: "glass",
    name: "Glass",
    subtitle: "雾透 · 微光",
    description: "透光的键面与细腻高光，映出轻柔层次。",
    accentHint: "强调色映入玻璃与图标",
  },
  {
    id: "lan",
    name: "Lan",
    subtitle: "直角 · 克制",
    description: "细边框与直角键面，兰心熟悉的清晰秩序。",
    accentHint: "强调色点亮功能键与文字",
  },
];

export function getTexture(id) {
  return textures.find((texture) => texture.id === id) || textures[3];
}
