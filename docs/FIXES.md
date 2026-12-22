

## B32 — Opaque layer and gap around the floating dock (1.2.2 / 127)

**Symptom.** The dock sat in an opaque bottom band; content stopped above it
instead of scrolling behind the translucent capsule.

**Cause.** The dock lived in the Scaffold `bottomBar` slot and content was
padded by the bottomBar height. That reserved strip shows the Scaffold
background, so the dock's glass never overlays content. The pre-Dec-12 0.12.5
fix had already solved this by overlaying the dock over full-size content, but
the F53 rewrite reintroduced bottomBar hosting.

**Fix.** Host the dock in a `Box` aligned `BottomCenter` outside any Scaffold
bar; make the capsule more transparent; have Gallery, Compress and Search add
`DockMetrics.ContentClearance` to their own scrollable bottom padding (Search
also keeps its field above the capsule while the dock is visible). Verified on
device (Photos, Compress, Search).
