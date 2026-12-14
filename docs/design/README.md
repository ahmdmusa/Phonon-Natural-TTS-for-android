# Design files

`icons/` holds the launcher icon at the sizes it was checked at, from 48 px to 512 px.
`icon-48-zoom.png` and `launcher-sizes*.png` are the enlarged checks used to judge how the
mark reads at small sizes.

`mockups/` is not a screenshot. Nothing here has been run on an Android device, so these are
layouts drawn with `render.py` from the same strings and the same order as the real screens,
to judge spacing and wording. Treat them as a drawing of the intended screen, not as evidence
of how the app renders.

`../build-logs/clean-clone-build.log` is the log of a build taken from a fresh clone of this
repository, kept because it is the only proof that the tree builds from nothing.
