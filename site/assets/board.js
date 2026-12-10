/* Murmur hero board: a split-flap departure board.
   One clock: a single timeout chain drives the intro and the idle refresh. It pauses when the
   tab is hidden or the board is off screen, and never runs under prefers-reduced-motion. */
(() => {
  const board = document.querySelector("[data-board]");
  if (!board) return;

  const reduce = matchMedia("(prefers-reduced-motion: reduce)").matches;
  const FLAPS = " ABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789.:-";
  const WIDTH = { time: 5, dest: 20, app: 10, status: 9 };

  // Illustrative departures (".example" hosts on purpose: nothing here is real data).
  const POOL = [
    ["CDN.PHOTOS.EXAMPLE", "GALLERY", "LIVE"],
    ["METRICS.SDK.EXAMPLE", "KEYBOARD", "CANCELLED"],
    ["TIME.EXAMPLE.ORG", "SYSTEM", "DONE"],
    ["PUSH.EXAMPLE.NET", "MESSAGES", "LIVE"],
    ["TELEMETRY.EXAMPLE.IO", "TV REMOTE", "CANCELLED"],
    ["API.EXAMPLE.BANK", "BANKING", "LIVE"],
    ["DL.BADCDN.EXAMPLE", "PDF TOOLS", "THREAT"],
    ["FEEDS.EXAMPLE.COM", "NEWS", "LIVE"],
  ];

  const pad = (s, n) => (s.toUpperCase() + " ".repeat(n)).slice(0, n);
  const clock = (offsetMin = 0) => {
    const d = new Date(Date.now() - offsetMin * 60000);
    return String(d.getHours()).padStart(2, "0") + ":" + String(d.getMinutes()).padStart(2, "0");
  };

  // Build flap cells from the static text (which is what no-JS visitors and crawlers see).
  const rows = [...board.querySelectorAll(".board-row")].map((row, i, all) => {
    const fields = {}, orig = {};
    for (const key of Object.keys(WIDTH)) {
      const el = row.querySelector(".f-" + key);
      const target = key === "time" ? clock(all.length - 1 - i) : el.textContent.trim();
      const wrap = document.createElement("span");
      wrap.className = "flaps";
      const cells = [];
      orig[key] = target;
      const text = pad(target, WIDTH[key]);
      for (let c = 0; c < WIDTH[key]; c++) {
        const cell = document.createElement("span");
        cell.className = "cell";
        const glyph = document.createElement("i");
        glyph.textContent = reduce ? text[c] : " ";
        cell.append(glyph);
        wrap.append(cell);
        cells.push(glyph);
      }
      el.textContent = "";
      el.append(wrap);
      fields[key] = { cells, text: reduce ? text : " ".repeat(WIDTH[key]) };
    }
    return { row, fields, orig, kind: row.dataset.kind };
  });

  if (reduce) return;

  // Pending flap steps, run on one clock.
  let queue = [];
  const flip = (glyph, ch) => {
    glyph.textContent = ch;
    glyph.animate(
      [{ transform: "translateY(-45%) scaleY(0.55)", opacity: 0.35 }, { transform: "none", opacity: 1 }],
      { duration: 70, easing: "cubic-bezier(0.16, 1, 0.3, 1)" }
    );
  };
  const setField = (field, value, startAt) => {
    const next = pad(value, field.cells.length);
    for (let c = 0; c < next.length; c++) {
      if (field.text[c] === next[c]) continue;
      const turns = 2 + Math.floor(Math.random() * 4);   // a few random flaps, then the letter
      const t0 = startAt + c * 22;
      for (let k = 0; k < turns; k++) {
        const ch = FLAPS[Math.floor(Math.random() * FLAPS.length)];
        queue.push([t0 + k * 55, field.cells[c], ch]);
      }
      queue.push([t0 + turns * 55, field.cells[c], next[c]]);
    }
    field.text = next;
  };
  const setRow = (r, data, at) => {
    setField(r.fields.time, data.time, at);
    setField(r.fields.dest, data.dest, at + 60);
    setField(r.fields.app, data.app, at + 120);
    setField(r.fields.status, data.kind, at + 180);
    queue.push([at + 180, () => { r.row.dataset.kind = data.kind; r.kind = data.kind; }]);
  };

  let visible = true, running = false, t = 0, last = 0, nextIdle = 0, poolIx = 0;
  const TICK = 30;

  // Intro: the board fills row by row.
  rows.forEach((r, i) => {
    r.row.dataset.kind = "DONE";
    const target = {
      time: clock(rows.length - 1 - i),
      dest: r.orig.dest, app: r.orig.app, kind: r.kind,
    };
    setRow(r, target, 250 + i * 160);
  });
  nextIdle = 250 + rows.length * 160 + 2600;

  // Idle: every few seconds one departure leaves (LIVE to DONE) or a new one takes a finished slot.
  const idle = () => {
    const live = rows.filter((r) => r.kind === "LIVE");
    if (live.length > 1 && Math.random() < 0.4) {
      const r = live[Math.floor(Math.random() * live.length)];
      setField(r.fields.status, "DONE", t);
      queue.push([t, () => { r.row.dataset.kind = "DONE"; r.kind = "DONE"; }]);
    } else {
      const done = rows.filter((r) => r.kind === "DONE" || r.kind === "CANCELLED");
      const slot = (done.length ? done : rows)[Math.floor(Math.random() * (done.length || rows.length))];
      const [dest, app, kind] = POOL[poolIx++ % POOL.length];
      setRow(slot, { time: clock(0), dest, app, kind }, t);
    }
  };

  const step = () => {
    if (!visible || document.hidden) { running = false; return; }
    const now = performance.now();
    t += Math.min(now - last, 100);
    last = now;
    if (t >= nextIdle) { idle(); nextIdle = t + 3600 + Math.random() * 1400; }
    if (queue.length) {
      const due = [], later = [];
      for (const q of queue) (q[0] <= t ? due : later).push(q);
      queue = later;
      due.sort((a, b) => a[0] - b[0]).forEach((q) => (typeof q[1] === "function" ? q[1]() : flip(q[1], q[2])));
    }
    setTimeout(step, TICK);
  };
  const start = () => { if (running) return; running = true; last = performance.now(); step(); };

  new IntersectionObserver(([e]) => { visible = e.isIntersecting; if (visible) start(); }, { rootMargin: "80px" }).observe(board);
  document.addEventListener("visibilitychange", () => { if (!document.hidden) start(); });
  start();
})();
