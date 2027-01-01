import assert from "node:assert/strict";
import test from "node:test";
import { metaUpstream, rateAllowed } from "../src/index.js";

test("allowlist only public metadata, sensitive params rejected", () => {
  assert.equal(
    metaUpstream("/v1/meta/wikidata/w/api.php", new URLSearchParams("b=2&a=1")),
    "https://www.wikidata.org/w/api.php?a=1&b=2",
  );
  assert.equal(
    metaUpstream("/v1/meta/tvmaze/shows/42/cast", new URLSearchParams()),
    "https://api.tvmaze.com/shows/42/cast",
  );
  assert.equal(metaUpstream("/v1/meta/tvmaze/shows/42", new URLSearchParams("token=x")), null);
  assert.equal(metaUpstream("/v1/meta/evil/w/api.php", new URLSearchParams()), null);
  assert.equal(metaUpstream("/v1/meta/tvmaze/../admin", new URLSearchParams()), null);
});

test("rate bucket caps per window", () => {
  assert.equal(rateAllowed("t:1", 2, 1000), true);
  assert.equal(rateAllowed("t:1", 2, 1001), true);
  assert.equal(rateAllowed("t:1", 2, 1002), false);
  assert.equal(rateAllowed("t:1", 2, 62000), true);
});
