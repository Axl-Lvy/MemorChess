// Shows the app's MEMOR/CHESS wordmark in the header; site_name stays as the page title and search text.
(function () {
  function applyWordmark() {
    const title = document.querySelector(".md-header__topic .md-ellipsis");
    if (!title || title.querySelector(".mc-wordmark")) return;
    title.innerHTML =
      '<span class="mc-wordmark">MEMOR<b>/</b>CHESS</span><span class="mc-tag">Developer docs</span>';
  }

  if (document.readyState === "loading") {
    document.addEventListener("DOMContentLoaded", applyWordmark);
  } else {
    applyWordmark();
  }
})();
