/** Bottom tab bar: shows one tool panel at a time. */
import { emit } from "../core/events.js";
import { state } from "../core/state.js";

const tabs = [...document.querySelectorAll(".tab")];
const panels = [...document.querySelectorAll(".panel")];

export function openTab(name) {
  state.tab = name;
  for (const tab of tabs) tab.classList.toggle("is-on", tab.dataset.tab === name);
  for (const panel of panels) panel.hidden = panel.dataset.panel !== name;
  emit("tab-changed", name);
}

export function initTabs() {
  for (const tab of tabs) tab.addEventListener("click", () => openTab(tab.dataset.tab));
}
