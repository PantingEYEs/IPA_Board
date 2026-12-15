"use strict";

const ui = Object.fromEntries(Array.from(document.querySelectorAll("[id]"), node => [node.id, node]));
const canvas = ui.canvas;
const drawing = canvas.getContext("2d");
let session = "";
let receivedThrough = 0;
let connectionAttempt = 0;
let pollAttempt = 0;
let inputConnected = false;
let inputTarget = null;
let focusRevision = 1;
let page = null;
let pageId = "";
let key = null;
let draft = [];
let selected = new Set();
let busy = false;
let drag = null;
let transform = null;

function message(text, error = false) {
  ui.message.textContent = text;
  ui.message.dataset.error = String(error);
}

async function api(path, data = {}, headers = {}) {
  const controller = new AbortController();
  const timeout = setTimeout(() => controller.abort(), 7000);
  try {
    const response = await fetch("/api/" + path, {
      method: "POST",
      headers: {"Content-Type": "application/json", "X-IPA-Session": session,
        "X-IPA-After": String(receivedThrough), ...headers},
      body: JSON.stringify(data),
      cache: "no-store",
      signal: controller.signal
    });
    if (!response.ok) throw new Error(await response.text());
    return await response.json();
  } finally {
    clearTimeout(timeout);
  }
}

function original() {
  return key && page.rows[key.row][key.column].popup;
}

function dirty() {
  const saved = original();
  return saved && draft.some((item, i) => ["x", "y", "radius"].some(field => item[field] !== saved.items[i][field]));
}

function leaveDraft() {
  return !dirty() || window.confirm("Discard unsaved Popup changes?");
}

function controls() {
  ui.pages.disabled = busy;
  ui.reload.disabled = busy;
  ui.save.disabled = busy || !dirty();
  ui.discard.disabled = busy || !dirty();
  for (const button of [ui["align-x"], ui["align-y"], ui["equal-size"]]) {
    button.disabled = busy || selected.size < 2;
  }
  for (const input of ui.items.querySelectorAll("input")) input.disabled = busy;
  for (const button of ui.keys.querySelectorAll("button")) button.disabled = busy || button.dataset.popup !== "true";
}

function loadKey(nextKey) {
  key = nextKey;
  draft = original()?.items.map(item => ({...item})) ?? [];
  selected = new Set();
  drag = null;
  transform = null;
  ui["popup-editor"].hidden = !key;
  ui["key-label"].textContent = key ? page.rows[key.row][key.column].label : "";
  ui["item-count"].textContent = key ? String(draft.length) : "";
  renderKeys();
  renderItems();
  draw();
}

function renderKeys() {
  ui.keys.replaceChildren();
  let available = false;
  page?.rows.forEach((row, rowIndex) => {
    const rowView = document.createElement("div");
    rowView.className = "key-row";
    row.forEach((slot, column) => {
      const button = document.createElement("button");
      const current = key?.row === rowIndex && key?.column === column;
      button.type = "button";
      button.textContent = slot.label || "·";
      button.title = slot.label || "Unassigned";
      button.setAttribute("aria-label", `Row ${rowIndex + 1}, key ${column + 1}: ${button.title}`);
      button.setAttribute("aria-pressed", String(current));
      button.dataset.popup = String(Boolean(slot.popup));
      button.style.flexGrow = String(slot.weight);
      button.disabled = !slot.popup || busy;
      available ||= Boolean(slot.popup);
      button.onclick = () => {
        if (!current && leaveDraft()) {
          loadKey({row: rowIndex, column});
          message("");
        }
      };
      rowView.append(button);
    });
    ui.keys.append(rowView);
  });
  ui["key-help"].textContent = available
    ? "Choose a key with a configured Popup."
    : "This page has no configured Popups. Set up a Popup on your phone first.";
}

function round(value) { return Number(value.toPrecision(7)); }

function renderItems() {
  ui.items.replaceChildren();
  draft.forEach((item, index) => {
    const row = ui.items.insertRow();
    const checkbox = document.createElement("input");
    checkbox.type = "checkbox";
    checkbox.checked = selected.has(index);
    checkbox.setAttribute("aria-label", `Select item ${index + 1}`);
    checkbox.onchange = () => {
      if (checkbox.checked) selected.add(index);
      else selected.delete(index);
      draw();
      controls();
    };
    row.insertCell().append(checkbox);
    const label = row.insertCell();
    label.textContent = `${index + 1} · ${item.label || "Unassigned"}`;
    label.title = label.textContent;
    for (const field of ["x", "y", "radius"]) {
      const input = document.createElement("input");
      input.type = "text";
      input.inputMode = "decimal";
      input.value = String(round(item[field]));
      input.setAttribute("aria-label", `Item ${index + 1} ${field}`);
      const commitValue = () => {
        const raw = input.value.trim();
        if (input.value === String(round(item[field]))) return;
        const value = /^-?(?:\d+(?:\.\d*)?|\.\d+)(?:e[+-]?\d+)?$/i.test(raw) ? Math.fround(Number(raw)) : NaN;
        if (!Number.isFinite(value) || (field === "radius" && value <= 0)) {
          message("Enter finite coordinates and a positive radius.", true);
        } else {
          item[field] = value;
          diameter.textContent = String(round(item.radius * 2));
          message("");
          draw();
        }
        input.value = String(round(item[field]));
        controls();
      };
      input.onchange = commitValue;
      // Programmatic range edits dispatch input, but browsers may skip change on blur.
      input.onblur = commitValue;
      row.insertCell().append(input);
    }
    const diameter = row.insertCell();
    diameter.textContent = String(round(item.radius * 2));
  });
  controls();
}

function viewport(popup) {
  const bounds = [popup.anchor, ...popup.vertices];
  draft.forEach(item => bounds.push({x: item.x - item.radius, y: item.y - item.radius}, {x: item.x + item.radius, y: item.y + item.radius}));
  const left = Math.min(...bounds.map(point => point.x)), right = Math.max(...bounds.map(point => point.x));
  const top = Math.min(...bounds.map(point => point.y)), bottom = Math.max(...bounds.map(point => point.y));
  const scale = Math.min((canvas.width - 64) / Math.max(1, right - left), (canvas.height - 64) / Math.max(1, bottom - top));
  return {
    scale,
    x: value => (value - left) * scale + (canvas.width - (right - left) * scale) / 2,
    y: value => (value - top) * scale + (canvas.height - (bottom - top) * scale) / 2
  };
}

function draw() {
  drawing.clearRect(0, 0, canvas.width, canvas.height);
  const popup = original();
  if (!popup) return;
  transform = drag?.transform ?? viewport(popup);
  const {x, y, scale} = transform;
  drawing.beginPath();
  popup.vertices.forEach((point, index) => {
    if (index === 0) drawing.moveTo(x(point.x), y(point.y));
    else drawing.lineTo(x(point.x), y(point.y));
  });
  drawing.closePath();
  drawing.fillStyle = "#deeee4";
  drawing.fill("evenodd");
  drawing.strokeStyle = "#426d5c";
  drawing.lineWidth = 2;
  drawing.stroke();
  drawing.font = "15px system-ui";
  drawing.textAlign = "center";
  drawing.textBaseline = "middle";
  draft.forEach((item, index) => {
    drawing.beginPath();
    drawing.arc(x(item.x), y(item.y), item.radius * scale, 0, 2 * Math.PI);
    drawing.fillStyle = selected.has(index) ? "#277859" : "#fff";
    drawing.strokeStyle = "#17654d";
    drawing.fill();
    drawing.stroke();
    if (item.radius * scale >= 6) {
      drawing.fillStyle = selected.has(index) ? "#fff" : "#183c2d";
      drawing.fillText(String(index + 1), x(item.x), y(item.y));
    }
  });
  const ax = x(popup.anchor.x), ay = y(popup.anchor.y);
  drawing.beginPath();
  drawing.moveTo(ax - 7, ay); drawing.lineTo(ax + 7, ay);
  drawing.moveTo(ax, ay - 7); drawing.lineTo(ax, ay + 7);
  drawing.strokeStyle = "#984d37";
  drawing.stroke();
}

function coordinates(event) {
  const rect = canvas.getBoundingClientRect();
  return {
    x: (event.clientX - rect.left) * canvas.width / rect.width,
    y: (event.clientY - rect.top) * canvas.height / rect.height
  };
}

canvas.onpointerdown = event => {
  if (busy || !transform || drag || event.button !== 0) return;
  const point = coordinates(event);
  const index = draft.findLastIndex(item =>
    Math.hypot(transform.x(item.x) - point.x, transform.y(item.y) - point.y) <= item.radius * transform.scale);
  if (index < 0) return;
  const {x, y} = draft[index];
  drag = {index, x, y, point, transform, pointer: event.pointerId};
  selected.add(index);
  canvas.setPointerCapture(event.pointerId);
  renderItems();
  draw();
};
canvas.onpointermove = event => {
  if (drag?.pointer !== event.pointerId) return;
  const point = coordinates(event);
  const item = draft[drag.index];
  const snap = ui.snap.checked ? Math.round : value => value;
  const x = Math.fround(snap(drag.x + (point.x - drag.point.x) / drag.transform.scale));
  const y = Math.fround(snap(drag.y + (point.y - drag.point.y) / drag.transform.scale));
  if (!Number.isFinite(x) || !Number.isFinite(y)) return;
  item.x = x;
  item.y = y;
  draw();
};
function endDrag(event) {
  if (drag?.pointer !== event.pointerId) return;
  if (event.type === "pointercancel") Object.assign(draft[drag.index], {x: drag.x, y: drag.y});
  drag = null;
  renderItems();
  draw();
}
canvas.onpointerup = endDrag;
canvas.onpointercancel = endDrag;
canvas.onlostpointercapture = endDrag;

for (const [id, field] of [["align-x", "x"], ["align-y", "y"], ["equal-size", "radius"]]) {
  ui[id].onclick = () => {
    const indexes = [...selected].sort((a, b) => a - b);
    if (busy || indexes.length < 2) return;
    const value = draft[indexes[0]][field];
    indexes.forEach(index => { draft[index][field] = value; });
    renderItems();
    draw();
  };
}

async function openPage(id, restoreKey = false) {
  busy = true;
  controls();
  try {
    const data = await api("popup/page", {id});
    pageId = id;
    page = data;
    ui.pages.value = id;
    const previous = restoreKey ? key : null;
    loadKey(previous && page.rows[previous.row]?.[previous.column]?.popup ? previous : null);
    message("");
  } catch (error) {
    ui.pages.value = pageId;
    message(error.message, true);
  } finally {
    busy = false;
    controls();
  }
}

function focusedRemoteEditor() {
  const target = document.activeElement;
  return !document.hidden && document.hasFocus() && ui.editor.contains(target) &&
    target.matches("textarea, input[type=text], input[type=search], input[type=url], input[type=tel]") &&
    !target.matches(":disabled, [readonly]") ? target : null;
}

function updateInputFocus(refresh = false) {
  const target = focusedRemoteEditor();
  const changed = inputTarget !== target;
  if (changed) {
    inputTarget = target;
    ++focusRevision;
  }
  if (inputConnected && (changed || refresh)) pollRemoteInput(++pollAttempt);
}

async function connectBrowser(loadSettings = !session) {
  const attempt = ++connectionAttempt;
  inputConnected = false;
  ++pollAttempt;
  ui["retry-connection"].hidden = true;
  if (loadSettings) message("");
  try {
    const connection = await api("session");
    if (attempt !== connectionAttempt) return;
    session = connection.session;
    receivedThrough = 0;
    ui.editor.hidden = false;
    ui.connection.textContent = `Connected · Browser ${connection.browser}`;
    updateInputFocus();
    inputConnected = true;
    pollRemoteInput(++pollAttempt);
    if (loadSettings) await loadPopupPages();
  } catch (error) {
    if (attempt !== connectionAttempt) return;
    ui.connection.textContent = "Disconnected";
    if (loadSettings) message(error.message, true);
    ui["retry-connection"].hidden = false;
    if (session) setTimeout(() => {
      if (attempt === connectionAttempt) connectBrowser(false);
    }, 1500);
  }
}

async function pollRemoteInput(attempt) {
  if (attempt !== pollAttempt) return;
  if (inputTarget !== focusedRemoteEditor()) {
    updateInputFocus();
    return;
  }
  const target = inputTarget;
  try {
    const result = await api("input", {}, {"X-IPA-Focus": String(target ? focusRevision : -focusRevision)});
    if (attempt !== pollAttempt) return;
    if (!result.receiving) {
      ui["input-status"].textContent = "Reconnecting…";
      connectBrowser(false);
      return;
    }
    ui["input-status"].textContent = target ? "Ready for phone input" : "Click a text field to receive phone input";
    ui["retry-connection"].hidden = true;
    for (const event of result.events) {
      if (event.id <= receivedThrough) continue;
      receivedThrough = event.id;
      if (!target || target !== focusedRemoteEditor()) continue;
      if (typeof event.text === "string") applyRemoteText(target, event.text);
      else applyRemoteKey(target, event);
    }
  } catch (_) {
    if (attempt !== pollAttempt) return;
    ui["input-status"].textContent = "Waiting for phone…";
    ui["retry-connection"].hidden = false;
  }
  setTimeout(() => pollRemoteInput(attempt), 300);
}

ui["retry-connection"].onclick = () => connectBrowser();

async function loadPopupPages() {
  if (busy) return;
  let firstPageId;
  busy = true;
  controls();
  try {
    const {pages} = await api("popup/pages");
    ui.pages.replaceChildren(...pages.map(entry => new Option(entry.name, entry.id)));
    firstPageId = pages[0]?.id;
    if (!firstPageId) message("No keyboard pages are available.");
  } catch (error) {
    message(error.message, true);
  } finally {
    busy = false;
    controls();
  }
  if (firstPageId) await openPage(firstPageId);
}

ui.pages.onchange = () => {
  if (leaveDraft()) openPage(ui.pages.value);
  else ui.pages.value = pageId;
};
ui.reload.onclick = () => {
  if (!leaveDraft()) return;
  if (pageId) openPage(pageId, true);
  else loadPopupPages();
};
ui.discard.onclick = () => { if (leaveDraft()) { loadKey(key); message("Changes discarded."); } };
ui.save.onclick = async () => {
  if (busy || drag || !dirty()) return;
  busy = true;
  controls();
  try {
    page = await api("popup/save", {
      id: pageId, revision: page.revision, row: key.row, key: key.column,
      items: draft.map(({x, y, radius}) => ({x, y, radius}))
    });
    loadKey(key);
    message("Saved to IPA Board.");
  } catch (error) {
    message(error.message, true);
  } finally {
    busy = false;
    controls();
  }
};
window.addEventListener("beforeunload", event => {
  if (dirty()) { event.preventDefault(); event.returnValue = ""; }
});
window.addEventListener("pagehide", () => {
  inputConnected = false;
  ++connectionAttempt;
  ++pollAttempt;
  if (!session) return;
  fetch("/api/disconnect", {
    method: "POST", keepalive: true, body: "{}",
    headers: {"Content-Type": "application/json", "X-IPA-Session": session}
  }).catch(() => {});
});
window.addEventListener("pageshow", event => { if (event.persisted) connectBrowser(); });
for (const event of ["focusin", "focusout"]) {
  document.addEventListener(event, () => queueMicrotask(updateInputFocus));
}
window.addEventListener("focus", () => updateInputFocus(true));
window.addEventListener("blur", () => updateInputFocus());
document.addEventListener("visibilitychange", () => updateInputFocus(!document.hidden));
connectBrowser();
