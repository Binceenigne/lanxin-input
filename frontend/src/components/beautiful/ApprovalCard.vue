<!-- Adapted from Beautiful UI Vue ApprovalCard; MIT. Real actions are provided by slots. -->
<script setup lang="ts">
defineProps<{title:string;summary?:string;kind?:string}>()
</script>
<template><section class="approval-card" :data-agent-card="kind"><div class="approval-card__wrap"><div class="approval-card__card"><div class="approval-card__pad"><header class="approval-card__header"><strong class="approval-card__question">{{ title }}</strong></header><p v-if="summary" class="agent-card-summary">{{ summary }}</p><slot/><footer class="agent-card-footer"><slot name="actions"/></footer></div></div></div></section></template>
<style scoped>
.approval-card {
  display: flex;
  min-height: 196px;
  width: 100%;
  max-width: 320px;
  flex-direction: column;
  align-items: stretch;
}

.approval-card__open-btn {
  padding: 8px 12px;
  border: 0;
  border-radius: 7px;
  background: var(--surface);
  color: var(--ink);
  font-size: 12.5px;
  font-weight: 500;
  box-shadow: var(--shadow-btn);
  cursor: pointer;
  transition: background-color 150ms ease;
}

.approval-card__open-btn:hover {
  background: var(--hover);
}

.approval-card__wrap {
  width: 100%;
}

.approval-card__card {
  width: 100%;
  overflow: hidden;
  border-radius: 14px;
  background: var(--surface);
  box-shadow: var(--shadow-hairline);
}

.approval-card__pad {
  padding: 14px;
  animation: fade-up 350ms cubic-bezier(0.23, 1, 0.32, 1) both;
}

.approval-card__header {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 12px;
}

.approval-card__question {
  font-size: 13px;
  font-weight: 500;
  color: var(--ink);
}

.approval-card__dismiss {
  display: flex;
  width: 24px;
  height: 24px;
  flex-shrink: 0;
  align-items: center;
  justify-content: center;
  padding: 0;
  border: 0;
  border-radius: 7px;
  background: transparent;
  color: var(--ink-3);
  cursor: pointer;
  transition: background-color 100ms ease, color 100ms ease;
}

.approval-card__dismiss:hover {
  background: var(--hover);
  color: var(--ink);
}

.approval-card__options {
  display: flex;
  flex-direction: column;
  gap: 2px;
  margin-top: 8px;
}

.approval-card__option {
  display: flex;
  align-items: center;
  gap: 8px;
  margin: 0 -6px;
  padding: 4px 6px;
  border: 0;
  border-radius: 7px;
  background: transparent;
  text-align: left;
  cursor: pointer;
  transition: background-color 100ms ease;
}

.approval-card__option:hover {
  background: var(--hover);
}

.approval-card__option-indicator {
  display: flex;
  width: 16px;
  height: 16px;
  flex-shrink: 0;
  align-items: center;
  justify-content: center;
  transition: background-color 200ms ease, box-shadow 200ms ease, color 200ms ease;
  color: transparent;
}

.approval-card__option-indicator--radio {
  border-radius: 999px;
}

.approval-card__option-indicator--check {
  border-radius: 5px;
}

.approval-card__option-indicator--on {
  background: var(--ink);
  color: var(--surface);
}

.approval-card__option-indicator:not(.approval-card__option-indicator--on) {
  box-shadow: inset 0 0 0 1.5px var(--line-strong);
}

.approval-card__option-dot {
  display: block;
  width: 6px;
  height: 6px;
  border-radius: 999px;
  background: var(--surface);
  transition: transform 200ms ease;
  transform: scale(0);
}

.approval-card__option-indicator--on .approval-card__option-dot {
  transform: scale(1);
}

.approval-card__option-label {
  font-size: 13px;
  color: var(--ink-2);
  transition: color 200ms ease;
}

.approval-card__option-label--on {
  color: var(--ink);
}

.approval-card__custom {
  display: flex;
  align-items: center;
  gap: 8px;
  margin: 0 -6px;
  padding: 4px 6px;
  border-radius: 7px;
  transition: background-color 100ms ease;
  cursor: text;
}

.approval-card__custom:hover,
.approval-card__custom:focus-within {
  background: var(--hover);
}

.approval-card__custom-spacer {
  display: block;
  width: 16px;
  height: 16px;
  flex-shrink: 0;
}

.approval-card__custom-input {
  min-width: 0;
  flex: 1;
  border: 0;
  background: transparent;
  color: var(--ink);
  font-size: 13px;
  outline: none;
}

.approval-card__custom-input::placeholder {
  color: var(--ink-3);
}

.approval-card__footer {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 14px;
}

.approval-card__pager {
  display: flex;
  align-items: center;
  gap: 8px;
}

.approval-card__pager-btn {
  display: flex;
  width: 24px;
  height: 24px;
  align-items: center;
  justify-content: center;
  padding: 0;
  border: 0;
  border-radius: 5px;
  background: transparent;
  color: var(--ink-3);
  cursor: pointer;
  transition: background-color 100ms ease, color 100ms ease;
}

.approval-card__pager-btn:hover:enabled {
  background: var(--hover);
  color: var(--ink-2);
}

.approval-card__pager-btn:disabled {
  opacity: 0.35;
  cursor: default;
}

.approval-card__dots {
  display: flex;
  align-items: center;
  gap: 4px;
}

.approval-card__dot {
  width: 7px;
  height: 7px;
  padding: 0;
  border: 1.5px solid var(--ink-3);
  border-radius: 999px;
  background: transparent;
  cursor: pointer;
  transition: all 300ms ease;
}

.approval-card__dot--active {
  width: 9px;
  height: 9px;
  border-width: 2.5px;
  border-color: var(--ink);
}

.approval-card__dot--past {
  background: var(--ink-3);
  border-color: var(--ink-3);
}

.approval-card__dot:disabled {
  cursor: default;
}

.approval-card__send {
  display: flex;
  width: 28px;
  height: 28px;
  align-items: center;
  justify-content: center;
  margin-right: -2px;
  padding: 0;
  border: 0;
  border-radius: 8px;
  cursor: pointer;
  transition: background-color 200ms ease, color 200ms ease, transform 200ms ease;
  background: var(--field);
  color: var(--ink-3);
  box-shadow: var(--shadow-btn);
}

.approval-card__send:enabled {
  background: var(--ink);
  color: var(--surface);
  box-shadow: inset 0 1px 0 rgba(255, 255, 255, 0.14);
}

.approval-card__send:enabled:active {
  transform: scale(0.96);
}

.approval-card__sent {
  display: flex;
  height: 148px;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  gap: 8px;
}

.approval-card__sent-check {
  display: flex;
  width: 24px;
  height: 24px;
  align-items: center;
  justify-content: center;
  border-radius: 999px;
  background: var(--green);
  color: #fff;
  animation: pop-in 300ms cubic-bezier(0.23, 1, 0.32, 1) both;
}

.approval-card__sent-text {
  font-size: 13px;
  font-weight: 500;
  color: var(--ink);
  animation: fade-up 350ms cubic-bezier(0.23, 1, 0.32, 1) 100ms both;
}

.approval-card__start-over {
  margin-top: 4px;
  padding: 0;
  border: 0;
  background: transparent;
  color: var(--ink-2);
  font-size: 12px;
  font-weight: 500;
  cursor: pointer;
}

.approval-card__start-over:hover {
  text-decoration: underline;
  color: var(--ink);
}

@keyframes fade-up {
  from {
    opacity: 0;
    transform: translateY(6px);
  }
  to {
    opacity: 1;
    transform: translateY(0);
  }
}

@keyframes pop-in {
  from {
    opacity: 0;
    transform: scale(0.92);
  }
  to {
    opacity: 1;
    transform: scale(1);
  }
}

@media (prefers-reduced-motion: reduce) {
  .approval-card__pad,
  .approval-card__sent-check,
  .approval-card__sent-text {
    animation-duration: 0.01ms !important;
    animation-iteration-count: 1 !important;
  }
}
</style>

<style scoped>
.approval-card{width:100%;min-height:0;padding:0;margin:12px 0;max-width:none}.approval-card__wrap{width:100%;max-width:none}.approval-card__card{background:var(--surface);border:1px solid var(--line);border-radius:8px;box-shadow:none}.approval-card__pad{padding:16px}.approval-card__question{font-size:14px;color:var(--text)}.agent-card-summary{font-size:13px;color:var(--muted);line-height:1.6;margin:8px 0 12px;overflow-wrap:anywhere}.agent-card-footer{display:flex;flex-wrap:wrap;gap:12px;margin-top:12px}.agent-card-footer:empty{display:none}
</style>
