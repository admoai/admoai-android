Verbatim copies of admoai/adhub `shared/interactiveexperience/contract/fixtures/decision/`
(contract pack, admoai/adhub#7127, commit 5566d97e2). `decision/request-types-survey-only.json` comes from
the Preference Collector declaration (admoai/adhub#8195, commit 68e326cc6); re-copy it from main once that PR merges.
`decision/creative-descriptor-preference-collector.json` comes from the contract pack's survey deltas (adhub F2,
branch `feat/preference-collector-contract-pack`, commit c542d77ee); re-copy it from main once that PR merges.
Never edit by hand; re-copy when the pack changes.

`bridge/` is a verbatim copy of admoai/adhub main `shared/interactiveexperience/contract/fixtures/bridge/`
(#7162, #7170, the per-entry prefill rule #7299 and the handshake deadlines #7844, synced from #7844). `tolerated/` holds messages
the page accepts after dropping entries, each with its `.outcome.json`; the SDK never sends them. Never edit by hand; re-copy it
from main when the pack changes.
`context.json` is the identity the SDK minted for one controller: `instanceId` is the descriptor's
`formInstanceId`; `channel` is random per controller and reaches the page only in the launch URL's fragment.
