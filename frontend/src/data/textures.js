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
  {
    id: "trigger",
    name: "Trigger",
    subtitle: "柔凸 · 内凹",
    description: "近色键面从背景轻轻浮起，按下时转为柔和内凹。",
    accentHint: "强调色点亮字面与确认键",
  },
  {
    id: "flat",
    name: "Flat",
    subtitle: "纯色 · 撞色",
    description: "小圆角纯色块，没有边框和阴影，沿用当前配色的撞色方案。",
    accentHint: "与其他质感共用强调色与功能键配色",
  },
];

export function getTexture(id) {
  return textures.find((texture) => texture.id === id) || textures[3];
}
