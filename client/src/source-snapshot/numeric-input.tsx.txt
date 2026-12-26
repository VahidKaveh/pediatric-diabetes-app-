import {
  useEffect, useRef, useState,
  type ClipboardEvent, type FocusEvent, type InputHTMLAttributes,
  type KeyboardEvent, type MouseEvent,
} from "react";
import { parseDecimalInput } from "./settings-validation";

/* Numeric fields on the family phone (2026-12-25, real-device report):
 *
 * 1. Touching/focusing a numeric field clears the displayed value so a
 *    fresh number can be typed without deleting the old one first
 *    (a default 0 included). The previous value is remembered: leaving
 *    the field empty — or with only a separator/sign, i.e. no number —
 *    restores it automatically. Typing a new number keeps the new one.
 *    The clear is display-only until the user types, so abandoning the
 *    field (back button, view change) never loses the old value.
 *
 * 2. Native text selection inside numeric fields is effectively off.
 *    On the owner's phone, select-all painted an opaque white frame
 *    over the whole page (1.6.0 and again on 1.7.0, after the native
 *    textColorHighlight fix), so the selection itself must not start:
 *    CSS user-select:none + touch-callout off (theme.css
 *    .numeric-no-select), selectstart cancelled, any selection that
 *    still forms is collapsed to the caret, Ctrl/Cmd+A is swallowed,
 *    and the long-press menu is blocked while the field holds text.
 *    Typing and deleting are untouched. Pasting stays possible: the
 *    field is empty right after focus, where the long-press menu is
 *    allowed, and pasted text is reduced to its first safe number
 *    token (Persian/Arabic/Latin digits, one decimal separator). */

const DIGITS = "0-9\\u06F0-\\u06F9\\u0660-\\u0669";
const NUMBER_TOKEN = new RegExp(
  `-?(?:[${DIGITS}]+(?:[.,\\u066B][${DIGITS}]*)?|[.,\\u066B][${DIGITS}]+)`,
);

/** First safe number token in pasted text, or null when there is none.
 *  A negative paste into a non-negative field is refused (never
 *  silently turned positive); a fractional paste into an integer
 *  field is refused unless the fraction is all zeros (129.0 -> 129). */
export function sanitizeNumericPaste(
  text: string,
  opts: { integer?: boolean; allowNegative?: boolean } = {},
): string | null {
  const match = NUMBER_TOKEN.exec(text);
  if (!match) return null;
  let token = match[0];
  if (token.startsWith("-") && !opts.allowNegative) return null;
  if (opts.integer) {
    const sep = token.search(/[.,\u066B]/);
    if (sep >= 0) {
      const fraction = token.slice(sep + 1).replace(/[0\u06F0\u0660]/g, "");
      if (fraction !== "") return null;
      token = token.slice(0, sep);
      if (token === "" || token === "-") return null;
    }
  }
  return token;
}

/** What leaving the field settles on: the typed text when it is a real
 *  number, otherwise the value from before focus. Empty, a lone
 *  separator/sign, or unreadable text all restore the previous value. */
export function numericBlurValue(
  typed: string,
  previous: string,
  isValid: (text: string) => boolean = (t) => parseDecimalInput(t) !== null,
): string {
  return typed.trim() !== "" && isValid(typed) ? typed : previous;
}

/** Long-press menu: never allowed. The earlier "only while empty"
 *  rule was the hole: focus clears the field, so a long-press right
 *  after touching a settings number (150/100) found an empty field,
 *  opened the Android Cut/Translate/Copy toolbar and painted the
 *  huge white overlay again (real phone, 1.8.1). Paste remains
 *  available from the keyboard clipboard; the native Activity also
 *  refuses the selection action mode outright. */
export function numericContextMenuAllowed(_currentText: string): boolean {
  return false;
}

export interface NumericInputProps
  extends Omit<InputHTMLAttributes<HTMLInputElement>,
    "value" | "onChange" | "onFocus" | "onBlur" | "type"> {
  value: string;
  onChange: (value: string) => void;
  integer?: boolean;
  allowNegative?: boolean;
  /** Extra validity for blur-restore (default: parses as a number). */
  isValidText?: (text: string) => boolean;
  onFocus?: () => void;
  onBlur?: () => void;
  /** Called instead of onChange(previous) when blur restores the
   *  pre-focus value (e.g. a nullable setting displayed as 0). */
  onRestorePrevious?: () => void;
  type?: "text" | "password";
}

export function NumericInput(props: NumericInputProps) {
  const {
    value, onChange, integer, allowNegative, isValidText,
    onFocus, onBlur, onRestorePrevious, className, inputMode, type, ...rest
  } = props;
  const [focused, setFocused] = useState(false);
  const [draft, setDraft] = useState(value);
  const previousRef = useRef(value);
  const draftRef = useRef(value);
  const focusedRef = useRef(false);
  const onChangeRef = useRef(onChange);
  onChangeRef.current = onChange;
  const isValidRef = useRef(isValidText);
  isValidRef.current = isValidText;
  /* Leaving without blur (back button, view change) must not discard
     a number the caregiver already typed. */
  useEffect(() => () => {
    if (!focusedRef.current) return;
    const typed = draftRef.current;
    const valid = isValidRef.current
      ? isValidRef.current(typed) : parseDecimalInput(typed) !== null;
    if (typed.trim() !== "" && valid) onChangeRef.current(typed);
  }, []);
  const inputRef = useRef<HTMLInputElement | null>(null);

  /* Outside changes (preset buttons, server refresh) show immediately
     while the field is not being edited. */
  useEffect(() => {
    if (!focused) setDraft(value);
    /* Server refresh while the cleared field is focused and still
       empty: the restore target follows the fresh value, so blur
       cannot resurrect the stale pre-focus number. */
    else if (draft === "" && value !== previousRef.current) {
      previousRef.current = value;
    }
  }, [value, focused, draft]);

  const collapseSelection = (el: HTMLInputElement | null) => {
    if (!el) return;
    try {
      const end = el.selectionEnd ?? el.value.length;
      if (el.selectionStart !== end) el.setSelectionRange(end, end);
    } catch { /* password fields may refuse selection APIs */ }
  };

  /* Belt and braces for the white frame: cancel selectstart before a
     selection can form, and collapse any selection the native layer
     still creates (double-tap word select, keyboard select-all). */
  useEffect(() => {
    const el = inputRef.current;
    if (!el) return;
    const onSelectStart = (e: Event) => e.preventDefault();
    const onSelectionChange = () => {
      if (document.activeElement === el) collapseSelection(el);
    };
    el.addEventListener("selectstart", onSelectStart);
    document.addEventListener("selectionchange", onSelectionChange);
    return () => {
      el.removeEventListener("selectstart", onSelectStart);
      document.removeEventListener("selectionchange", onSelectionChange);
    };
  }, []);

  const handleFocus = (e: FocusEvent<HTMLInputElement>) => {
    previousRef.current = value;
    setDraft(""); draftRef.current = "";
    setFocused(true); focusedRef.current = true;
    collapseSelection(e.currentTarget);
    onFocus?.();
  };

  const handleBlur = () => {
    const settled = numericBlurValue(draft, previousRef.current, isValidText);
    const restored = settled === previousRef.current
      && !(draft.trim() !== "" && (isValidText
        ? isValidText(draft) : parseDecimalInput(draft) !== null));
    setFocused(false); focusedRef.current = false;
    setDraft(settled); draftRef.current = settled;
    if (restored && onRestorePrevious) onRestorePrevious();
    else if (settled !== value) onChange(settled);
    onBlur?.();
  };

  const handlePaste = (e: ClipboardEvent<HTMLInputElement>) => {
    const pasted = e.clipboardData.getData("text");
    const safe = sanitizeNumericPaste(pasted, { integer, allowNegative });
    e.preventDefault();
    if (safe === null) return;
    const el = e.currentTarget;
    const start = el.selectionStart ?? draft.length;
    const end = el.selectionEnd ?? draft.length;
    const next = draft.slice(0, start) + safe + draft.slice(end);
    setDraft(next); draftRef.current = next;
    onChange(next);
    requestAnimationFrame(() => {
      try { el.setSelectionRange(start + safe.length, start + safe.length); }
      catch { /* ignore */ }
    });
  };

  const handleContextMenu = (e: MouseEvent<HTMLInputElement>) => {
    if (!numericContextMenuAllowed(draft)) e.preventDefault();
  };

  const handleKeyDown = (e: KeyboardEvent<HTMLInputElement>) => {
    if ((e.ctrlKey || e.metaKey) && e.key.toLowerCase() === "a") {
      e.preventDefault();
      collapseSelection(e.currentTarget);
    }
  };

  return (
    <input
      {...rest}
      ref={inputRef}
      type={type ?? "text"}
      inputMode={inputMode ?? (integer ? "numeric" : "decimal")}
      autoComplete={rest.autoComplete ?? "off"}
      autoCorrect="off"
      autoCapitalize="none"
      spellCheck={false}
      draggable={false}
      value={focused ? draft : value}
      onChange={(e) => {
        setDraft(e.target.value); draftRef.current = e.target.value;
        onChange(e.target.value);
      }}
      onFocus={handleFocus}
      onBlur={handleBlur}
      onPaste={handlePaste}
      onContextMenu={handleContextMenu}
      onKeyDown={handleKeyDown}
      onSelect={(e) => collapseSelection(e.currentTarget)}
      className={`numeric-no-select ${className ?? ""}`}
    />
  );
}
