// The native keyboard and the web preview share exactly these eight editable slots.
export const keyboardColorSlots = [
  { key: "canvas", label: "键盘背景", description: "按键背后的整体底色" },
  { key: "candidate", label: "候选栏背景", description: "本地候选词所在区域" },
  { key: "label", label: "主文字", description: "字母、候选与主要文字" },
  { key: "muted", label: "副文字", description: "拼音、副字符与弱化提示" },
  { key: "accent", label: "强调色", description: "主要动作、选中状态与图标" },
  { key: "accent2", label: "辅助色", description: "辅助按键与材质层次" },
  { key: "fill", label: "键帽填充", description: "按键表面的基础颜色" },
  { key: "border", label: "边框", description: "按键边缘与分隔线" },
];

const secondaryColors = {
  porcelain: "#7B91B5",
  rose: "#B28B9B",
  sage: "#8BA08F",
  sky: "#84AABD",
  ink: "#8F9DAF",
  iris: "#8D9DC6",
  ember: "#BF8F79",
  forest: "#7CA594",
};

export function normalizeHex(value) {
  if (typeof value !== "string") return null;
  const hex = value.trim().replace(/^#/, "");
  if (/^[\da-f]{3}$/i.test(hex))
    return (
      "#" +
      [...hex]
        .map((digit) => digit + digit)
        .join("")
        .toUpperCase()
    );
  return /^[\da-f]{6}$/i.test(hex) ? "#" + hex.toUpperCase() : null;
}

export function defaultKeyboardColors(theme) {
  return {
    canvas: normalizeHex(theme.bg),
    candidate: normalizeHex(theme.soft),
    label: normalizeHex(theme.text),
    muted: normalizeHex(theme.muted),
    accent: normalizeHex(theme.accent),
    accent2: secondaryColors[theme.id] || normalizeHex(theme.accent),
    fill: normalizeHex(theme.surface),
    border: normalizeHex(theme.line),
  };
}

export function resolveKeyboardColors(theme, overrides = {}) {
  const colors = defaultKeyboardColors(theme);
  for (const { key } of keyboardColorSlots) {
    const override = normalizeHex(overrides?.[key]);
    if (override) colors[key] = override;
  }
  return colors;
}

function luminance(hex) {
  const normalized = normalizeHex(hex) || "#000000";
  const channels = [1, 3, 5].map((start) => {
    const value = parseInt(normalized.slice(start, start + 2), 16) / 255;
    return value <= 0.04045 ? value / 12.92 : ((value + 0.055) / 1.055) ** 2.4;
  });
  return channels[0] * 0.2126 + channels[1] * 0.7152 + channels[2] * 0.0722;
}

// Action-key lettering is derived, not a ninth configurable colour slot.
export function textOnColor(background) {
  const value = luminance(background);
  const dark = luminance("#172235");
  const whiteContrast = 1.05 / (value + 0.05);
  const darkContrast =
    (Math.max(value, dark) + 0.05) / (Math.min(value, dark) + 0.05);
  return whiteContrast >= darkContrast ? "#FFFFFF" : "#172235";
}

// Native metadata is authoritative; the fallback uses TextureKeyColors' same role mix.
/** @param {string|null} nativeFace @returns {string} */
export function functionKeyFill(colors, texture, nativeFace = null) {
  const native = normalizeHex(nativeFace);
  if (native) return native;
  function mix(a, b, amount) {
    const left = normalizeHex(a) || '#FFFFFF', right = normalizeHex(b) || '#000000';
    const t = Math.fround(amount), inverse = Math.fround(1 - t);
    return '#' + [1, 3, 5].map(start => Math.trunc(Math.fround(
      Math.fround(parseInt(left.slice(start, start + 2), 16) * inverse) +
      Math.fround(parseInt(right.slice(start, start + 2), 16) * t)
    )).toString(16).padStart(2, '0')).join('').toUpperCase();
  }
  return texture === 'trigger'
    ? mix(mix(colors.canvas, colors.fill, .30), colors.accent2, .08)
    : mix(colors.fill, colors.accent2, .15);
}
