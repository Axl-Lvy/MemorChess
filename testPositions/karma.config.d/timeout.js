// Walking thousands of positions takes longer than mocha's 2 second default on wasm.
config.set({
  client: {
    mocha: {
      timeout: 60000
    }
  }
});
