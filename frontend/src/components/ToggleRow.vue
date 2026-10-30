<script setup>
import { useId } from "vue";
import UiIcon from "./UiIcon.vue";
import FeatureHelp from "./FeatureHelp.vue";

const props = defineProps({
  label: String,
  description: String,
  modelValue: Boolean,
  disabled: Boolean,
  icon: String,
  help: { type: String, default: "" },
});
const emit = defineEmits(["update:modelValue"]);
const descriptionId = useId();
function toggle() {
  if (!props.disabled) emit("update:modelValue", !props.modelValue);
}
</script>

<template>
  <div
    class="toggle-row"
    :class="{
      'is-selected': modelValue,
      'is-disabled': disabled,
      'has-help': help,
    }"
  >
    <button
      type="button"
      role="switch"
      :aria-label="label"
      :aria-describedby="description ? descriptionId : undefined"
      :aria-checked="modelValue"
      :disabled="disabled"
      class="toggle-row-main"
      @click="toggle"
    >
      <span v-if="icon" class="row-icon"
        ><UiIcon :name="icon" :size="21"
      /></span>
      <span class="row-text">
        <span class="row-label">{{ label }}</span>
        <span v-if="description" :id="descriptionId" class="row-description">{{
          description
        }}</span>
      </span>
      <span
        class="square-switch"
        :class="{ checked: modelValue }"
        aria-hidden="true"
        ><span></span
      ></span>
    </button>
    <FeatureHelp v-if="help" class="toggle-row-help" :kind="help" />
  </div>
</template>

<style scoped>
.toggle-row.toggle-row {
  display: flex;
  align-items: stretch;
  width: 100%;
  min-width: 0;
  padding: 0;
  gap: 0;
  color: var(--text);
  background: transparent;
  transition: background-color 160ms ease;
}
.toggle-row.toggle-row.is-selected {
  background: color-mix(in srgb, var(--tint) 55%, var(--surface));
}
.toggle-row.toggle-row:not(.is-disabled):hover:where(html[data-hover="true"] *),
.toggle-row.toggle-row:focus-within {
  background: var(--tint);
}
.toggle-row-main {
  display: flex;
  align-items: center;
  flex: 1;
  gap: 15px;
  width: 100%;
  min-width: 0;
  min-height: 72px;
  padding: 19px 20px;
  border: 0;
  border-radius: 0;
  background: transparent;
  color: inherit;
  font: inherit;
  text-align: left;
  cursor: pointer;
  -webkit-tap-highlight-color: transparent;
}
.toggle-row-main:hover:where(html[data-hover="true"] *),
.toggle-row-main:active {
  background: transparent;
}
.toggle-row-main:focus-visible {
  outline: 2px solid var(--accent);
  outline-offset: -3px;
}
.toggle-row-main:disabled {
  opacity: 0.5;
  cursor: not-allowed;
}
.toggle-row.has-help .toggle-row-main {
  padding-right: 5px;
}
.toggle-row-help {
  display: flex;
  align-items: center;
  flex: none;
  padding-right: 8px;
}
.toggle-row-main .square-switch {
  margin-left: auto;
}
.toggle-row-main .row-icon {
  background: transparent;
}
@media (max-width: 640px) {
  .toggle-row-main {
    padding: 17px 16px;
    gap: 12px;
  }
  .toggle-row.has-help .toggle-row-main {
    padding-right: 3px;
  }
  .toggle-row-help {
    padding-right: 4px;
  }
  .toggle-row-main .row-icon {
    width: 27px;
    height: 32px;
  }
}
@media (prefers-reduced-motion: reduce) {
  .toggle-row.toggle-row {
    transition: none;
  }
}
</style>
