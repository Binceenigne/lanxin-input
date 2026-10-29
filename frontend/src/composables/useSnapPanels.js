import { nextTick, onMounted, onBeforeUnmount, ref } from "vue";
import { state } from "../workspace";

// One viewport, one active panel. Only this component scrolls; the app shell stays still.
export function useSnapPanels(active, count) {
  const viewport = ref(null);
  let frame = 0;
  let observer;
  const reduced = () =>
    state.reducedMotion ||
    window.matchMedia("(prefers-reduced-motion: reduce)").matches;
  async function select(index, instant = false) {
    active.value = Math.max(0, Math.min(count - 1, index));
    await nextTick();
    const el = viewport.value;
    if (!el) return;
    el.scrollTo({
      left: active.value * el.clientWidth,
      behavior: instant || reduced() ? "instant" : "smooth",
    });
  }
  function onScroll() {
    cancelAnimationFrame(frame);
    frame = requestAnimationFrame(() => {
      const el = viewport.value;
      if (el?.clientWidth)
        active.value = Math.max(
          0,
          Math.min(count - 1, Math.round(el.scrollLeft / el.clientWidth)),
        );
    });
  }
  onMounted(() => {
    observer = new ResizeObserver(() => select(active.value, true));
    if (viewport.value) observer.observe(viewport.value);
  });
  onBeforeUnmount(() => {
    observer?.disconnect();
    cancelAnimationFrame(frame);
  });
  return { viewport, select, onScroll };
}
