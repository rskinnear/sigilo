import { Keyboard } from "./engine/sigilo-engine.mjs";

const $ = (id) => document.getElementById(id);
const get = (f) => fetch(`data/${f}`).then((r) => { if (!r.ok) throw new Error(f); return r.text(); });
const store = {
  get: (k) => { try { return localStorage.getItem(`sigilo.${k}`); } catch { return null; } },
  set: (k, v) => { try { localStorage.setItem(`sigilo.${k}`, v); } catch { return false; /* private window, or full */ } return true; },
};

$("screen").classList.add("loading");
const [esWords, esPairs, enWords, enPairs, practiceEs, practiceEn] = await Promise.all(
  ["es.words.txt", "es.pairs.txt", "en.words.txt", "en.pairs.txt", "practice.es.txt", "practice.en.txt"].map(get),
);
const kb = new Keyboard("es", esWords, esPairs, enWords, enPairs);
const phrases = { es: practiceEs.trim().split("\n"), en: practiceEn.trim().split("\n") };

// What is written: finished text, and the taps of the word in progress. A tap is where it fell, the shift it had,
// when, and, if the letter is not just the nearest key, which one it is and whether it was chosen by hand.
let text = "";
let taps = [];
let shift = true; // false, true for one letter, or "all"
let symbols = 0; // 0 for letters, or the page of symbols
let last = null; // the last word put in, so it can be swapped or undone
let written = []; // every word put in, to unlearn the ones that get erased
let reopened = null; // a finished word being edited again, until something in it changes
let pointer = "mouse";
let practice = null;

const LETTER = /[\p{L}']+/gu;
const sentence = () => text.slice(Math.max(...[".", "?", "!", "\n"].map((c) => text.lastIndexOf(c))) + 1);
const before = () => sentence().match(LETTER) ?? [];
const previous = () => before().at(-1) ?? null;
const floats = (points, i) => Float32Array.from(points, (p) => p[i]);
const cased = (word, up) => (up === "all" ? word.toUpperCase() : up ? word[0].toUpperCase() + word.slice(1) : word);
const startsSentence = () => /(^|[.?!\n]\s*)$/.test(text);
const autoShift = () => { if (shift !== "all") shift = startsSentence(); };
const upOf = (t) => (t.length > 1 && t.every((x) => x[2] === "all") ? "all" : Boolean(t[0][2]));

function read() {
  const r = kb.tap(floats(taps, 0), floats(taps, 1), before());
  const typed = taps.map((t) => t[4] ?? kb.letters[nearest(t)]).join("");
  // A letter chosen by hand is meant, and a word that was only looked at stays as it was.
  const keep = reopened || taps.some((t) => t[5]) || r.correction === typed;
  return { typed, correction: keep ? null : r.correction, candidates: r.candidates };
}

function put(word, info) {
  const prev = previous();
  const start = text.length;
  text += word + " ";
  last = { start, word, prev, learnAs: word, ...info };
  kb.learn(prev, last.learnAs);
  written.push(last);
  taps = [];
  reopened = null;
  if (shift !== "all") shift = false;
  remember();
}

/** Unlearns what is no longer in the text. */
function dropErased() {
  let changed = false;
  while (written.length && written.at(-1).start >= text.length) {
    const w = written.pop();
    kb.unlearn(w.prev, w.learnAs);
    changed = true;
  }
  if (changed) remember();
}

function swap(word) {
  const { start, up, options, kind, trace } = last;
  text = text.slice(0, start);
  dropErased();
  put(cased(word, up), { up, options, kind, trace, learnAs: word });
}

function finishWord() {
  if (!taps.length) return false;
  if (reopened) { put(reopened.word, { kind: "edit", options: [], learnAs: reopened.learnAs }); return true; }
  const up = upOf(taps);
  const r = read();
  const word = r.correction ?? r.typed;
  const trace = taps.some((t) => t[4]) ? null : taps;
  put(cased(word, up), { up, kind: "tap", learnAs: word, typed: r.correction && cased(r.typed, up) !== cased(word, up) ? r.typed : null, options: [r.typed, ...r.candidates], trace });
  return true;
}

function swipe(points) {
  if (taps.length) finishWord();
  const up = shift;
  const options = kb.swipe(floats(points, 0), floats(points, 1), before());
  if (options.length) put(cased(options[0], up), { up, kind: "swipe", learnAs: options[0], options, trace: points });
}

function space() {
  if (!finishWord() && text && !/\s$/.test(text)) text += " ";
}

function punctuation(c) {
  finishWord();
  text = text.replace(/ $/, "") + c + (c === "\n" ? "" : " ");
  last = null;
  autoShift();
}

function symbol(c) {
  if (",?!:;)".includes(c)) return punctuation(c);
  // Right after a letter, with no space in between, it is part of the same thing: "well-known", "ana@".
  if (finishWord()) text = text.slice(0, -1);
  else if ("'’".includes(c)) text = text.replace(/(\p{L}) $/u, "$1");
  if (/\d/.test(c)) text = text.replace(/(\d[.,]?) $/, "$1");
  text += c;
  last = null;
  if ("¿¡".includes(c) && /(^|[.?!\n]\s*)[¿¡]$/.test(text) && shift !== "all") shift = true;
}

const plain = (c) => (c === "ñ" ? c : c.normalize("NFD")[0]);

/** Turns the word the text ends in back into taps, so it can go on being written. */
function reopen() {
  const word = text.match(/\p{L}+$/u)?.[0];
  if (taps.length || !word) return;
  const keys = [...word.toLowerCase()].map((c) => kb.letters.indexOf(plain(c)));
  if (keys.includes(-1) || keys.length !== word.length) return;
  text = text.slice(0, -word.length);
  const learnAs = written.at(-1)?.start === text.length ? written.at(-1).learnAs : word;
  dropErased();
  const all = word.length > 1 && word === word.toUpperCase();
  taps = keys.map((k, i) => [kb.x[k], kb.y[k], all ? "all" : i === 0 && word[0] !== word[0].toLowerCase(), 0, i && !all ? word[i] : word[i].toLowerCase()]);
  reopened = { word, learnAs };
  last = null;
}

function eraseLetter() {
  if (taps.length) { taps.pop(); reopened = null; } else text = [...text].slice(0, -1).join("");
  last = null;
  dropErased();
  if (!taps.length) autoShift();
}

function eraseWord() {
  if (taps.length) { taps = []; reopened = null; } else text = text.replace(/(\S+\s*|\s+)$/, "");
  last = null;
  dropErased();
  autoShift();
}

function backspace() {
  if (!taps.length && last && text.length === last.start + last.word.length + 1) {
    // Right after a correction it gives back what was typed; right after a swipe it takes the whole word.
    if (last.typed) { swap(last.typed); return; }
    if (last.kind === "swipe") { eraseWord(); return; }
  }
  eraseLetter();
  reopen();
}

/** Held down it goes on: letters, faster and faster, and then whole words. */
let erasing = 0;
function holdErase() {
  stopErase();
  backspace();
  const began = performance.now();
  const step = () => {
    const held = performance.now() - began;
    const words = held > 1900;
    if (words) eraseWord(); else eraseLetter();
    draw();
    erasing = text || taps.length ? setTimeout(step, words ? Math.max(80, 200 - (held - 1900) * 0.06) : Math.max(35, 120 - held * 0.055)) : 0;
  };
  erasing = setTimeout(step, 400);
}
function stopErase() {
  if (!erasing) return;
  clearTimeout(erasing);
  erasing = 0;
  reopen();
  draw();
}

const remember = () => { if (kb.learning) store.set("learned", kb.save()); };

// Drawing

const SYMBOLS = ["", "1234567890@#$%&-+()/¿?¡!\"':", "~`|^°€£¥¢©_=[]{}<>\\…;*«»•–—"];
// Held down, a key offers these. The first one is taken by just letting go.
const MORE = {
  q: "1", w: "2", e: "é3èëê", r: "4", t: "5", y: "6", u: "úü7ùû", i: "í8ìïî", o: "ó9òöôõº", p: "0",
  a: "áàäâãª", s: "ß", c: "ç", n: "ñ", ".": "?!¿¡:;",
  '"': "“”«»", "'": "’‘", "-": "–—•", $: "€£¥¢", "/": "\\|", "(": "[{<", ")": "]}>",
};
let unit = 40;
const keyEls = [];

function layKeys() {
  const box = $("letters");
  box.querySelectorAll(".key").forEach((e) => e.remove());
  keyEls.length = 0;
  unit = box.clientWidth / 10;
  const h = kb.rowHeight * unit;
  box.style.height = `${h * 3}px`;
  const add = (label, x, y, w, cls = "") => {
    const e = document.createElement("div");
    e.className = `key ${cls}`;
    Object.assign(e.style, { left: `${x * unit}px`, top: `${y}px`, width: `${w * unit}px`, height: `${h}px` });
    const s = document.createElement("span");
    s.textContent = label;
    e.append(s);
    box.append(e);
    return e;
  };
  for (let i = 0; i < kb.letters.length; i++) {
    const e = add(kb.letters[i], kb.x[i] - 0.5, (kb.y[i] / kb.rowHeight - 0.5) * h, 1);
    e.dataset.hint = MORE[kb.letters[i]]?.match(/\d/)?.[0] ?? "";
    keyEls.push(e);
  }
  const side = (label, name, x, act) => {
    const e = add(label, x, 2 * h, 1.5, "side");
    e.setAttribute("role", "button");
    e.setAttribute("aria-label", name);
    e.addEventListener("pointerdown", (ev) => { ev.preventDefault(); ev.stopPropagation(); e.setPointerCapture(ev.pointerId); act(); draw(); });
    return e;
  };
  shiftEl = side("⇧", "Mayúsculas", 0, pressShift);
  const erase = side("⌫", "Borrar", 8.5, holdErase);
  for (const end of ["pointerup", "pointercancel", "lostpointercapture"]) erase.addEventListener(end, stopErase);
  const c = $("trail");
  c.width = box.clientWidth * devicePixelRatio;
  c.height = h * 3 * devicePixelRatio;
}
let shiftEl;
let shiftAt = -1e4;

function pressShift() {
  if (symbols) { symbols = 3 - symbols; return; }
  const again = performance.now() - shiftAt < 350;
  shiftAt = performance.now();
  shift = shift === "all" ? false : again ? "all" : !shift;
}

/** The letters a held key offers, over it. The finger slides to one and lets go. */
function openMore(anchor, options) {
  const board = $("keyboard").getBoundingClientRect();
  // On the right they open to the left, so that the first one is always over the key.
  const flip = anchor.left + options.length * unit > board.right;
  const shown = flip ? [...options].reverse() : [...options];
  const left = flip ? anchor.right - shown.length * unit : anchor.left;
  const box = $("more");
  box.replaceChildren(...shown.map((c) => { const s = document.createElement("span"); s.textContent = c; return s; }));
  Object.assign(box.style, { left: `${left - board.left}px`, top: `${anchor.top - board.top - 54}px`, gridTemplateColumns: `repeat(${shown.length}, ${unit}px)` });
  box.hidden = false;
  const more = {
    value: "",
    move(x) {
      const i = Math.min(shown.length - 1, Math.max(0, Math.floor((x - left) / unit)));
      more.value = shown[i];
      [...box.children].forEach((s, j) => s.classList.toggle("on", i === j));
    },
    close() { box.hidden = true; },
  };
  more.move(anchor.left + anchor.width / 2);
  return more;
}
const HOLD = 400;

function bottomKeys() {
  const keys = [
    ["123", () => { symbols = symbols ? 0 : 1; }], [",", () => punctuation(",")], ["español · english", space, "space"],
    [".", null], ["↵", () => punctuation("\n")],
  ];
  const els = keys.map(([label, act, cls]) => {
    const b = document.createElement("button");
    b.textContent = label;
    if (cls) { b.className = cls; b.setAttribute("aria-label", "Espacio"); }
    if (act) b.addEventListener("pointerdown", (e) => { e.preventDefault(); act(); draw(); });
    return b;
  });
  $("bottom").replaceChildren(...els);
  modeEl = els[0];
  const dot = els[3];
  dot.dataset.hint = "?!";
  let timer = 0;
  let more = null;
  dot.addEventListener("pointerdown", (e) => {
    e.preventDefault();
    dot.setPointerCapture(e.pointerId);
    timer = setTimeout(() => { more = openMore(dot.getBoundingClientRect(), MORE["."]); }, HOLD);
  });
  dot.addEventListener("pointermove", (e) => more?.move(e.clientX));
  const end = (e) => {
    clearTimeout(timer);
    if (e.type === "pointerup") { if (more) symbol(more.value); else punctuation("."); }
    more?.close();
    more = null;
    draw();
  };
  dot.addEventListener("pointerup", end);
  dot.addEventListener("pointercancel", end);
}
let modeEl;

function draw() {
  let options = [];
  let chosen = -1;
  let choose = () => {};
  if (taps.length) {
    const r = read();
    const up = upOf(taps);
    $("current").textContent = cased(r.typed, up);
    options = [r.typed, ...r.candidates.filter((c) => c !== r.typed)].slice(0, 3);
    chosen = Math.max(0, options.indexOf(r.correction ?? r.typed));
    const raw = options;
    options = options.map((o) => cased(o, up));
    choose = (o, i) => put(o, { up, kind: "pick", options: [], learnAs: raw[i] });
  } else {
    $("current").textContent = "";
    const fresh = last && text.length === last.start + last.word.length + 1;
    if (fresh && last.kind === "swipe") {
      options = last.options.slice(0, 3).map((o) => cased(o, last.up));
      chosen = options.indexOf(last.word);
      choose = (o, i) => swap(last.options[i]);
    } else {
      const raw = kb.next(before());
      options = raw.map((o) => cased(o, shift));
      choose = (o, i) => put(o, { up: shift, kind: "pick", options: [], learnAs: raw[i] });
    }
  }
  $("text").textContent = text;
  $("bar").replaceChildren(...options.map((o, i) => {
    const b = document.createElement("button");
    b.textContent = o;
    if (i === chosen) b.className = "chosen";
    b.addEventListener("pointerdown", (e) => { e.preventDefault(); choose(o, i); draw(); });
    return b;
  }));
  keyEls.forEach((e, i) => {
    const c = symbols ? SYMBOLS[symbols][i] ?? "" : kb.letters[i];
    e.firstChild.textContent = shift && !symbols ? c.toUpperCase() : c;
  });
  $("letters").classList.toggle("symbols", symbols > 0);
  shiftEl.firstChild.textContent = symbols ? (symbols === 1 ? "=\\<" : "123") : shift === "all" ? "⇪" : "⇧";
  shiftEl.classList.toggle("on", !symbols && Boolean(shift));
  modeEl.textContent = symbols ? "abc" : "123";
  $("screen").scrollTop = 1e6;
  if (practice) check();
}

// Fingers

const fingers = new Map();
const at = (e) => {
  const r = $("letters").getBoundingClientRect();
  return [(e.clientX - r.left) / unit, (e.clientY - r.top) / unit, shift, Math.round(e.timeStamp)];
};
const nearest = ([x, y]) => {
  let b = 0;
  for (let i = 1; i < kb.letters.length; i++) if ((kb.x[i] - x) ** 2 + (kb.y[i] - y) ** 2 < (kb.x[b] - x) ** 2 + (kb.y[b] - y) ** 2) b = i;
  return b;
};

$("letters").addEventListener("pointerdown", (e) => {
  e.preventDefault();
  // A second finger down ends the first one's letter: people overlap them when they type fast.
  for (const f of fingers.values()) if (!f.swiping) lift(f);
  $("letters").setPointerCapture(e.pointerId);
  pointer = e.pointerType;
  const p = at(e);
  const key = nearest(p);
  keyEls[key].classList.add("down");
  const f = { points: [p], key, swiping: false, done: false, more: null, timer: 0 };
  const more = MORE[symbols ? SYMBOLS[symbols][key] : kb.letters[key]];
  if (more) f.timer = setTimeout(() => {
    const [a, b] = [f.points[0], f.points.at(-1)];
    if (!f.done && !f.swiping && Math.hypot(a[0] - b[0], a[1] - b[1]) < 0.35) f.more = openMore(keyEls[key].getBoundingClientRect(), more);
  }, HOLD);
  fingers.set(e.pointerId, f);
});
$("letters").addEventListener("pointermove", (e) => {
  const f = fingers.get(e.pointerId);
  if (!f || f.done) return;
  if (f.more) { f.more.move(e.clientX); return; }
  for (const ev of e.getCoalescedEvents?.() ?? [e]) f.points.push(at(ev));
  const [a, b] = [f.points[0], f.points.at(-1)];
  if (!f.swiping && !symbols && Math.hypot(a[0] - b[0], a[1] - b[1]) > 0.75) { f.swiping = true; keyEls[f.key].classList.remove("down"); }
  if (f.swiping) trail(f.points);
});
const up = (e) => {
  const f = fingers.get(e.pointerId);
  if (!f) return;
  fingers.delete(e.pointerId);
  if (e.type === "pointercancel") { clearTimeout(f.timer); f.more?.close(); keyEls[f.key].classList.remove("down"); trail([]); return; }
  lift(f);
};
$("letters").addEventListener("pointerup", up);
$("letters").addEventListener("pointercancel", up);

function lift(f) {
  if (f.done) return;
  f.done = true;
  clearTimeout(f.timer);
  keyEls[f.key].classList.remove("down");
  f.more?.close();
  if (f.swiping) { swipe(f.points); trail([]); }
  else if (symbols) { const c = f.more?.value ?? SYMBOLS[symbols][f.key]; if (c) symbol(c); }
  else if (f.more && /[\dªº]/.test(f.more.value)) symbol(f.more.value);
  else if (f.more) letter([kb.x[f.key], kb.y[f.key], shift, f.points[0][3], f.more.value, true]);
  else letter([f.points[0][0], f.points[0][1], shift, f.points[0][3]]);
  draw();
}

function letter(t) {
  if (!taps.length && /[\p{L}\d.,;:!?)\]}”»%]$/u.test(text)) text += " ";
  taps.push(t);
  reopened = null;
  if (shift !== "all") shift = false;
}

function trail(points) {
  const c = $("trail").getContext("2d");
  c.setTransform(devicePixelRatio, 0, 0, devicePixelRatio, 0, 0);
  c.clearRect(0, 0, 1e4, 1e4);
  if (points.length < 2) return;
  c.strokeStyle = getComputedStyle(document.documentElement).getPropertyValue("--accent");
  c.lineWidth = 6; c.lineCap = c.lineJoin = "round"; c.globalAlpha = 0.7;
  c.beginPath();
  points.slice(-60).forEach(([x, y], i) => c[i ? "lineTo" : "moveTo"](x * unit, y * unit));
  c.stroke();
}

// Practice: known sentences, so that what went wrong can be counted.

const traces = JSON.parse(store.get("traces") ?? "[]");
let lang = "es";
const onlyWords = (s) => (s.toLowerCase().match(LETTER) ?? []).join(" ");
let full = false;

function startOver() {
  text = ""; taps = []; last = null; written = []; reopened = null; shift = true;
}

function newPhrase() {
  practice = { target: phrases[lang][Math.floor(Math.random() * phrases[lang].length)], started: 0, seen: 0 };
  startOver();
  $("target").textContent = practice.target;
  score();
}

function check() {
  const words = practice.target.split(" ");
  const done = before();
  if (!practice.started && (done.length || taps.length)) practice.started = performance.now();
  if (last && !last.counted && done.length > practice.seen && done.length <= words.length) {
    last.counted = true;
    practice.seen = done.length;
    const target = words[done.length - 1];
    if (last.trace && pointer !== "keyboard") {
      traces.push({ target, by: pointer, before: words.slice(0, done.length - 1).slice(-3), kind: last.kind, got: last.word.toLowerCase(),
        ok: last.word.toLowerCase() === target.toLowerCase(), points: last.trace.map(([x, y, , t]) => [+x.toFixed(2), +y.toFixed(2), t]) });
      full = !store.set("traces", JSON.stringify(traces));
      score();
    }
  }
  if (!taps.length && done.length >= words.length && onlyWords(text) === practice.target) {
    const minutes = (performance.now() - practice.started) / 60000;
    const speed = Math.round(practice.target.length / 5 / minutes);
    newPhrase();
    score(`${speed} palabras por minuto.`);
  }
}

function score(note = "") {
  const line = (kind, name) => {
    const t = traces.filter((x) => x.kind === kind);
    return t.length ? `${name}: ${Math.round((100 * t.filter((x) => x.ok).length) / t.length)}% a la primera (${t.length}).` : "";
  };
  if (full) note = "No queda lugar para guardar más trazos: descargalos. " + note;
  $("score").textContent = [note, line("swipe", "Deslizando"), line("tap", "Tocando")].filter(Boolean).join(" ")
    || "Escribí la frase tocando o deslizando. Los trazos quedan en este navegador.";
}

function setMode(on) {
  $("practice").hidden = !on;
  $("mode-practice").setAttribute("aria-pressed", on);
  $("mode-free").setAttribute("aria-pressed", !on);
  if (on) newPhrase(); else { practice = null; startOver(); }
  draw();
}
$("mode-free").onclick = () => setMode(false);
$("mode-practice").onclick = () => setMode(true);
$("skip").onclick = () => { newPhrase(); draw(); };
$("practice-lang").onclick = (e) => { lang = lang === "es" ? "en" : "es"; e.target.textContent = lang === "es" ? "Español" : "English"; newPhrase(); draw(); };
$("download").onclick = () => {
  const a = document.createElement("a");
  a.href = URL.createObjectURL(new Blob([traces.map((t) => JSON.stringify(t)).join("\n")], { type: "application/jsonl" }));
  a.download = "sigilo-trazos.jsonl";
  a.click();
  setTimeout(() => URL.revokeObjectURL(a.href), 1000);
};

// Learning: off until the person says yes.

function setLearning(on) {
  kb.learning = on;
  store.set("learning", on ? "yes" : "no");
  if (on) kb.restore(store.get("learned") ?? "");
  $("learning").checked = on;
}
function listLearned() {
  const words = kb.learned().map((l) => l.split("\t"));
  $("learned-count").textContent = words.length ? `${words.length} palabras, solo en este navegador.` : "Todavía nada.";
  $("learned-list").replaceChildren(...words.slice(0, 200).map(([w, n]) => {
    const li = document.createElement("li");
    const b = document.createElement("button");
    b.textContent = "Olvidar";
    b.onclick = () => { kb.forget(w); store.set("learned", kb.save()); listLearned(); draw(); };
    li.append(`${w} · ${n}`, b);
    return li;
  }));
}
$("open-learned").onclick = () => { listLearned(); $("learned").showModal(); };
$("learned-close").onclick = () => $("learned").close();
$("learning").onchange = (e) => { setLearning(e.target.checked); listLearned(); draw(); };
$("forget-all").onclick = () => { kb.forgetAll(); store.set("learned", ""); listLearned(); draw(); };
$("ask-yes").onclick = () => { setLearning(true); $("ask").close(); };
$("ask-no").onclick = () => { setLearning(false); $("ask").close(); };

// A computer's own keyboard writes too, as if each key had been tapped in its centre.
addEventListener("keydown", (e) => {
  if (e.ctrlKey || e.metaKey || e.altKey || document.querySelector("dialog[open]") || e.target.closest?.("nav, #practice")) return;
  const i = kb.letters.indexOf(e.key.toLowerCase());
  if (e.key === "Backspace") backspace();
  else if (e.key === " ") space();
  else if (e.key === "Enter") punctuation("\n");
  else if (e.key === ".") punctuation(e.key);
  else if (i >= 0) { pointer = "keyboard"; letter([kb.x[i], kb.y[i], shift || e.shiftKey, Math.round(e.timeStamp)]); }
  else if (SYMBOLS.some((p) => p.includes(e.key)) && e.key.length === 1) symbol(e.key);
  else return;
  e.preventDefault();
  draw();
});

addEventListener("blur", stopErase);
bottomKeys();
layKeys();
new ResizeObserver(() => { layKeys(); draw(); }).observe($("letters"), { box: "border-box" });
const choice = store.get("learning");
if (choice === null) $("ask").showModal(); else setLearning(choice === "yes");
draw();
document.body.dataset.ready = "yes";
