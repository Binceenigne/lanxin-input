<script setup>
import { useId } from "vue";
const props = defineProps({
  label: String,
  description: String,
  modelValue: Number,
  min: Number,
  max: Number,
  step: { type: Number, default: 1 },
  unit: { type: String, default: "" },
});
const emit = defineEmits(["update:modelValue"]);
const id = useId();
function set(event) {
  let n = Number(event.target.value);
  if (Number.isFinite(n))
    emit("update:modelValue", Math.min(props.max, Math.max(props.min, n)));
}
function setIfValid(event) {
  const raw = event.target.value;
  if (raw === "") return;
  const n = Number(raw);
  if (Number.isFinite(n) && n >= props.min && n <= props.max)
    emit("update:modelValue", n);
}
</script>
<template>
  <div class="range-field">
    <div class="range-label">
      <label :for="id">{{ label }}</label
      ><span class="range-number"
        ><input
          type="number"
          :aria-label="label + '数值'"
          :value="modelValue"
          :min="min"
          :max="max"
          :step="step"
          @input="setIfValid"
          @change="set"
          @blur="set"
        /><span>{{ unit }}</span></span
      >
    </div>
    <p v-if="description" class="row-description">{{ description }}</p>
    <input
      :id="id"
      type="range"
      :value="modelValue"
      :min="min"
      :max="max"
      :step="step"
      @input="set"
    />
    <div class="range-bounds">
      <span>{{ min }}{{ unit }}</span
      ><span>{{ max }}{{ unit }}</span>
    </div>
  </div>
</template>
