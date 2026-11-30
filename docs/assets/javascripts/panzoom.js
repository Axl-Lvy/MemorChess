// Pan and zoom for diagram cards, inline like Mermaid on GitHub, plus a larger popup behind the Expand button.
(function () {
  const PAD = 24;
  const MAX_INLINE_HEIGHT = 560;
  const MIN_INLINE_SCALE = 0.75;
  const MAX_POPUP_SCALE = 1.25;
  const MIN_SCALE = 0.15;
  const MAX_SCALE = 8;
  const ZOOM_STEP = 1.25;
  const PAN_STEP = 120;

  const CONTROLS = [
    ["", "", ""],
    ["up", "↑", "Pan up"],
    ["", "", ""],
    ["left", "←", "Pan left"],
    ["reset", "⟲", "Reset view"],
    ["right", "→", "Pan right"],
    ["", "", ""],
    ["down", "↓", "Pan down"],
    ["", "", ""],
  ];

  /** Fits the whole diagram in the card, but never below 75 % so labels stay readable. */
  function inlineScale(viewportWidth, diagramWidth, diagramHeight) {
    const fitWidth = (viewportWidth - PAD * 2) / diagramWidth;
    const fitHeight = (MAX_INLINE_HEIGHT - PAD * 2) / diagramHeight;
    return Math.max(MIN_INLINE_SCALE, Math.min(1, fitWidth, fitHeight));
  }

  class PanZoom {
    constructor(viewport, svg, { wheelNeedsCtrl, start }) {
      this.viewport = viewport;
      this.start = start;
      const box = svg.viewBox.baseVal;
      this.width = box.width;
      this.height = box.height;
      svg.setAttribute("width", this.width);
      svg.setAttribute("height", this.height);
      svg.style.maxWidth = "none";
      this.layer = document.createElement("div");
      this.layer.className = "mc-layer";
      this.layer.append(svg);
      viewport.replaceChildren(this.layer, this.controls());
      this.reset();
      this.listen(wheelNeedsCtrl);
    }

    listen(wheelNeedsCtrl) {
      const viewport = this.viewport;
      viewport.onwheel = (event) => {
        if (wheelNeedsCtrl && !(event.ctrlKey || event.metaKey)) return;
        event.preventDefault();
        const rect = viewport.getBoundingClientRect();
        this.zoomAt(Math.exp(-event.deltaY * 0.0015), event.clientX - rect.left, event.clientY - rect.top);
      };
      let drag = null;
      viewport.onpointerdown = (event) => {
        // Inline, a touch drag must scroll the page; only the popup takes touch for panning.
        const touchScrollsPage = event.pointerType === "touch" && wheelNeedsCtrl;
        if (event.target.closest(".mc-controls") || touchScrollsPage) return;
        drag = { dx: event.clientX - this.x, dy: event.clientY - this.y };
        viewport.setPointerCapture(event.pointerId);
        viewport.classList.add("mc-viewport--dragging");
      };
      viewport.onpointermove = (event) => {
        if (!drag) return;
        this.x = event.clientX - drag.dx;
        this.y = event.clientY - drag.dy;
        this.apply();
      };
      viewport.onpointerup = viewport.onpointercancel = () => {
        drag = null;
        viewport.classList.remove("mc-viewport--dragging");
      };
    }

    controls() {
      const pad = document.createElement("div");
      pad.className = "mc-controls";
      for (const [action, symbol, label] of CONTROLS) {
        pad.append(action ? this.button(action, symbol, label) : document.createElement("span"));
      }
      const zoom = document.createElement("div");
      zoom.className = "mc-controls__zoom";
      zoom.append(this.button("out", "−", "Zoom out"), this.button("in", "+", "Zoom in"));
      pad.append(zoom);
      pad.addEventListener("click", (event) => {
        const action = event.target.closest("button")?.dataset.mcAction;
        if (action) this.act(action);
      });
      return pad;
    }

    button(action, symbol, label) {
      const button = document.createElement("button");
      button.type = "button";
      button.className = "mc-btn mc-btn--square";
      button.dataset.mcAction = action;
      button.setAttribute("aria-label", label);
      button.textContent = symbol;
      return button;
    }

    act(action) {
      const cx = this.viewport.clientWidth / 2;
      const cy = this.viewport.clientHeight / 2;
      const actions = {
        up: () => this.pan(0, PAN_STEP),
        down: () => this.pan(0, -PAN_STEP),
        left: () => this.pan(PAN_STEP, 0),
        right: () => this.pan(-PAN_STEP, 0),
        in: () => this.zoomAt(ZOOM_STEP, cx, cy),
        out: () => this.zoomAt(1 / ZOOM_STEP, cx, cy),
        reset: () => this.reset(),
      };
      actions[action]();
    }

    apply() {
      this.layer.style.transform = `translate(${this.x}px, ${this.y}px) scale(${this.scale})`;
    }

    pan(dx, dy) {
      this.x += dx;
      this.y += dy;
      this.apply();
    }

    zoomAt(factor, cx, cy) {
      const next = Math.min(MAX_SCALE, Math.max(MIN_SCALE, this.scale * factor));
      this.x = cx - ((cx - this.x) * next) / this.scale;
      this.y = cy - ((cy - this.y) * next) / this.scale;
      this.scale = next;
      this.apply();
    }

    reset() {
      const w = this.viewport.clientWidth;
      const h = this.viewport.clientHeight;
      if (this.start === "popup") {
        this.scale = Math.min(MAX_POPUP_SCALE, (w - PAD * 2) / this.width);
        this.x = (w - this.width * this.scale) / 2;
        this.y = this.height * this.scale < h ? (h - this.height * this.scale) / 2 : PAD;
      } else {
        this.scale = inlineScale(w, this.width, this.height);
        this.x = Math.max(PAD, (w - this.width * this.scale) / 2);
        this.y = PAD;
      }
      this.apply();
    }
  }

  let popup = null;

  function ensurePopup() {
    if (popup) return popup;
    popup = document.createElement("dialog");
    popup.className = "mc-popup";
    popup.innerHTML =
      '<div class="mc-diagram__bar"><span class="mc-diagram__title"></span>' +
      '<span class="mc-diagram__hint">scroll to zoom · drag to pan · Esc to close</span>' +
      '<button type="button" class="mc-btn mc-btn--square" data-mc-close aria-label="Close">✕</button></div>' +
      '<div class="mc-viewport"></div>';
    popup.querySelector("[data-mc-close]").addEventListener("click", () => popup.close());
    popup.addEventListener("click", (event) => {
      if (event.target === popup) popup.close();
    });
    document.body.append(popup);
    return popup;
  }

  function openPopup(figure) {
    const dialog = ensurePopup();
    dialog.querySelector(".mc-diagram__title").textContent =
      figure.querySelector(".mc-diagram__title").textContent;
    dialog.showModal();
    new PanZoom(dialog.querySelector(".mc-viewport"), figure.mcSvgSource.cloneNode(true), {
      wheelNeedsCtrl: false,
      start: "popup",
    });
  }

  window.mcDiagrams.onRender((figure, svg) => {
    const viewport = figure.querySelector(".mc-viewport");
    const box = svg.viewBox.baseVal;
    const scale = inlineScale(viewport.clientWidth, box.width, box.height);
    viewport.style.height = `${Math.min(MAX_INLINE_HEIGHT, box.height * scale + PAD * 2)}px`;
    figure.mcSvgSource = svg.cloneNode(true);
    new PanZoom(viewport, svg, { wheelNeedsCtrl: true, start: "inline" });
  });

  document.addEventListener("click", (event) => {
    const expand = event.target.closest("[data-mc-expand]");
    if (expand) openPopup(expand.closest(".mc-diagram"));
  });

  // Instant navigation (links, Back, Forward) keeps the page alive, so a diagram from the old page must not stay on top.
  window.document$?.subscribe(() => {
    if (popup?.open) popup.close();
  });
})();
