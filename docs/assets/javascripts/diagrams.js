// Renders the Mermaid fences into diagram cards in the site's colours, again on every page change and colour-scheme switch.
(function () {
  const MERMAID_URL = "https://cdn.jsdelivr.net/npm/mermaid@11.4.1/dist/mermaid.esm.min.mjs";
  const TITLES = [
    [/^(flowchart|graph)\b/, "Flowchart"],
    [/^sequenceDiagram\b/, "Sequence diagram"],
    [/^stateDiagram/, "State diagram"],
    [/^erDiagram\b/, "Entity relationship diagram"],
  ];

  const renderCallbacks = [];
  window.mcDiagrams = {
    onRender(callback) {
      renderCallbacks.push(callback);
    },
  };

  let mermaidModule = null;
  let renderCount = 0;
  let warned = false;
  // Page changes and scheme switches can overlap; rendering one batch at a time keeps one card per diagram.
  let queue = Promise.resolve();

  function schedule(job) {
    queue = queue.then(job, job);
  }

  function warnOnce(error) {
    if (warned) return;
    warned = true;
    console.warn("MemorChess docs: diagrams stay as source text.", error);
  }

  function loadMermaid() {
    if (!mermaidModule) {
      mermaidModule = import(MERMAID_URL).then((module) => module.default);
      mermaidModule.catch(() => {
        mermaidModule = null;
      });
    }
    return mermaidModule;
  }

  function token(name) {
    return getComputedStyle(document.body).getPropertyValue(name).trim();
  }

  function mermaidConfig() {
    const font = "Nunito, sans-serif";
    return {
      startOnLoad: false,
      theme: "base",
      securityLevel: "strict",
      fontFamily: font,
      themeVariables: {
        fontFamily: font,
        fontSize: "15px",
        background: token("--mc-panel"),
        primaryColor: token("--mc-panel2"),
        primaryTextColor: token("--mc-ink"),
        primaryBorderColor: token("--mc-action"),
        secondaryColor: token("--mc-panel3"),
        tertiaryColor: token("--mc-bg2"),
        lineColor: token("--mc-ink3"),
        textColor: token("--mc-ink2"),
        mainBkg: token("--mc-panel2"),
        nodeBorder: token("--mc-action"),
        clusterBkg: token("--mc-bg2"),
        clusterBorder: token("--mc-line2"),
        edgeLabelBackground: token("--mc-panel"),
        actorBkg: token("--mc-panel2"),
        actorBorder: token("--mc-action"),
        actorTextColor: token("--mc-ink"),
        actorLineColor: token("--mc-line2"),
        signalColor: token("--mc-ink2"),
        signalTextColor: token("--mc-ink"),
        labelBoxBkgColor: token("--mc-panel2"),
        labelBoxBorderColor: token("--mc-action"),
        labelTextColor: token("--mc-ink"),
        loopTextColor: token("--mc-ink2"),
        noteBkgColor: token("--mc-bg2"),
        noteBorderColor: token("--mc-progress"),
        noteTextColor: token("--mc-ink2"),
        activationBkgColor: token("--mc-panel3"),
        attributeBackgroundColorOdd: token("--mc-panel"),
        attributeBackgroundColorEven: token("--mc-panel2"),
      },
      sequence: {
        useMaxWidth: false,
        wrap: true,
        width: 155,
        actorMargin: 24,
        messageMargin: 44,
        messageFontSize: 15,
        noteFontSize: 14,
        actorFontSize: 15,
        boxMargin: 10,
      },
      flowchart: { useMaxWidth: false, wrappingWidth: 180 },
      er: { useMaxWidth: false },
      state: { useMaxWidth: false },
    };
  }

  function titleFor(source) {
    const first = source.trim();
    const match = TITLES.find(([pattern]) => pattern.test(first));
    return match ? match[1] : "Diagram";
  }

  function buildFigure(source) {
    const figure = document.createElement("figure");
    figure.className = "mc-diagram";
    figure.dataset.source = source;
    const bar = document.createElement("div");
    bar.className = "mc-diagram__bar";
    const title = document.createElement("span");
    title.className = "mc-diagram__title";
    title.textContent = titleFor(source);
    const hint = document.createElement("span");
    hint.className = "mc-diagram__hint";
    hint.textContent = "drag to pan · Ctrl + scroll to zoom";
    const expand = document.createElement("button");
    expand.type = "button";
    expand.className = "mc-btn mc-btn--primary";
    expand.dataset.mcExpand = "";
    expand.textContent = "⤢ Expand";
    bar.append(title, hint, expand);
    const viewport = document.createElement("div");
    viewport.className = "mc-viewport";
    figure.append(bar, viewport);
    return figure;
  }

  async function draw(mermaid, figure) {
    renderCount += 1;
    const { svg } = await mermaid.render(`mc-diagram-${renderCount}`, figure.dataset.source);
    const viewport = figure.querySelector(".mc-viewport");
    viewport.innerHTML = svg;
    const element = viewport.querySelector("svg");
    renderCallbacks.forEach((callback) => callback(figure, element));
  }

  async function renderPage() {
    const sources = [...document.querySelectorAll("pre.diagram")];
    if (sources.length === 0) return;
    let mermaid;
    try {
      mermaid = await loadMermaid();
    } catch (error) {
      warnOnce(error);
      return;
    }
    mermaid.initialize(mermaidConfig());
    for (const pre of sources) {
      const figure = buildFigure(pre.textContent);
      pre.replaceWith(figure);
      try {
        await draw(mermaid, figure);
      } catch (error) {
        figure.replaceWith(pre);
        warnOnce(error);
      }
    }
  }

  async function rerenderAll() {
    const figures = [...document.querySelectorAll("figure.mc-diagram")];
    if (figures.length === 0) return;
    const mermaid = await loadMermaid();
    mermaid.initialize(mermaidConfig());
    for (const figure of figures) {
      try {
        await draw(mermaid, figure);
      } catch (error) {
        warnOnce(error);
      }
    }
  }

  new MutationObserver(() => schedule(rerenderAll)).observe(document.body, {
    attributes: true,
    attributeFilter: ["data-md-color-scheme"],
  });

  if (window.document$) {
    window.document$.subscribe(() => schedule(renderPage));
  } else {
    schedule(renderPage);
  }
})();
