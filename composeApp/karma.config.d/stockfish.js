// Serve the lite engine files that the engine tests install from (see syncStockfishTestFiles), so
// no test downloads the engine from the CDN.
config.files.push({
    pattern: require("path").resolve(config.basePath, "kotlin", "stockfish-test", "**/*"),
    included: false,
    served: true,
    watched: false,
    nocache: false
});
config.proxies["/stockfish-test/"] = "/base/kotlin/stockfish-test/";
