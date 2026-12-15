"use strict";

const remoteGraphemes = typeof Intl.Segmenter === "function" ? new Intl.Segmenter() : null;

function adjacentCharacter(text, position, step) {
  if (remoteGraphemes) {
    const segments = remoteGraphemes.segment(text);
    const segment = segments.containing(step < 0 ? position - 1 : position);
    return segment ? segment.index + (step < 0 ? 0 : segment.segment.length) : position;
  }
  if (step < 0) return position - (Array.from(text.slice(0, position)).pop()?.length ?? 0);
  return position + (Array.from(text.slice(position))[0]?.length ?? 0);
}

function remoteCaret(text, position, key, documentBoundary) {
  const start = text.slice(0, position).lastIndexOf("\n") + 1;
  const newline = text.indexOf("\n", position);
  const end = newline < 0 ? text.length : newline;
  switch (key) {
    case "Home": return documentBoundary ? 0 : start;
    case "End": return documentBoundary ? text.length : end;
    case "ArrowLeft": return adjacentCharacter(text, position, -1);
    case "ArrowRight": return adjacentCharacter(text, position, 1);
    case "ArrowUp": {
      if (start === 0) return 0;
      const precedingStart = text.slice(0, start - 1).lastIndexOf("\n") + 1;
      return Math.min(precedingStart + position - start, start - 1);
    }
    case "ArrowDown": {
      if (newline < 0) return text.length;
      const nextEnd = text.indexOf("\n", end + 1);
      return Math.min(end + 1 + position - start, nextEnd < 0 ? text.length : nextEnd);
    }
    case "PageUp": return 0;
    case "PageDown": return text.length;
    default: return null;
  }
}

function applyRemoteKey(target, {key, modifiers}) {
  const shiftKey = Boolean(modifiers & 0x22);
  const ctrlKey = Boolean(modifiers & 0x11);
  const altKey = Boolean(modifiers & 0x44);
  const metaKey = Boolean(modifiers & 0x88);
  const options = {key, shiftKey, ctrlKey, altKey, metaKey, bubbles: true, cancelable: true};
  const accepted = target.dispatchEvent(new KeyboardEvent("keydown", options));
  if (accepted) editRemoteText(target, options);
  target.dispatchEvent(new KeyboardEvent("keyup", options));
}

function applyRemoteText(target, data, inputType = "insertText", start = target.selectionStart, end = target.selectionEnd) {
  if (!target.dispatchEvent(new InputEvent("beforeinput", {bubbles: true, cancelable: true, data, inputType}))) return;
  target.setRangeText(data ?? "", start, end, "end");
  target.dispatchEvent(new InputEvent("input", {bubbles: true, data, inputType}));
}

function editRemoteText(target, {key, shiftKey, ctrlKey, altKey, metaKey}) {
  let {selectionStart: start, selectionEnd: end} = target;
  const modified = ctrlKey || metaKey || altKey;
  if ((ctrlKey || metaKey) && !altKey && key.toLowerCase() === "a") {
    target.setSelectionRange(0, target.value.length);
    return;
  }

  const backwards = target.selectionDirection === "backward";
  const caret = backwards ? start : end;
  const anchor = backwards ? end : start;
  const position = remoteCaret(target.value, caret, key, ctrlKey || metaKey);
  if (position !== null) {
    if (shiftKey) {
      target.setSelectionRange(Math.min(anchor, position), Math.max(anchor, position),
        position < anchor ? "backward" : "forward");
    } else {
      const edge = key === "ArrowLeft" ? start : key === "ArrowRight" ? end : position;
      const next = start !== end ? edge : position;
      target.setSelectionRange(next, next);
    }
    return;
  }
  if (modified) return;
  if (target instanceof HTMLInputElement && (key === "Enter" || key === "Tab")) return;

  let data = key === "Enter" ? "\n" : key === "Tab" ? "\t" : key;
  let inputType = key === "Enter" ? "insertLineBreak" : "insertText";
  if (key === "Backspace" || key === "Delete") {
    if (start === end) {
      if (key === "Backspace") start = adjacentCharacter(target.value, start, -1);
      else end = adjacentCharacter(target.value, end, 1);
    }
    if (start === end) return;
    data = null;
    inputType = key === "Backspace" ? "deleteContentBackward" : "deleteContentForward";
  } else if (data.length !== 1) return;

  applyRemoteText(target, data, inputType, start, end);
}
