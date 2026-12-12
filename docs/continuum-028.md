# AXIOM 0.28 Continuum Beta 2

Base: original 0.27 Cosmic Observatory, not Living Universe 0.30/0.31.

## Intended behavior
- One persistent procedural world. New world and branches archive the previous checkpoint.
- Fixed isotropic viewport. No camera zoom/pan; escaped packets and ships leave the model.
- Activity-scoped simulation clock independent of rendering and modal sheets; pauses when the activity stops. No offline simulation.
- Old presets remain as test fixtures, not a user-facing mode. External manual events remain explicit experiments.
- Finite particle budget; changing quality does not reset or discard matter.
- Original launcher, mathematical laboratory, civilization agents and observation tools retained.

## Effective physical model
- Existing reciprocal inter-body solver and KDK integrator retained.
- Internal gravity: exact softened pairs up to 48 packets per cloud, bounded local mass grid otherwise. Loose debris also mutually attracts. No artificial owner-centre spring in persistent worlds. Grid crossing and ownership transitions are approximate; do not claim exact global energy conservation.
- Thermal gas expansion converts heat into separating relative motion. Original contacts and phase hysteresis retained. Whole-packet chemistry accepts only H/O with appropriate mass ratio; no arbitrary elemental transmutation.
- Capture and ejection check relative binding. Body radius and dominant material follow the current mass distribution.
- Stars have an effective finite fuel reservoir and produce an actual compact remnant and ejecta. Not nuclear reaction networks or relativistic stellar physics. Remnant material composition is approximate.
- Causal heat fronts withdraw heat from matter and reabsorb a finite amount at crossing particles. External manual experiments remain accounted separately.
- Temperature-aware batched particles, interpolated temperatures, size-based stroke, glow, original stellar/compact effects.
- Schema 3 archives contain particles, body state, agent/quantum/learning snapshots, PRNG states, escaped mass/heat, active event and fronts, remnant effects, fuel and history. Reads prior 0.28 schema 1/2. 0.30/0.31 saves deliberately not imported.
- Short rewind and world branching are implemented, but exact trajectory reproducibility across changed quality, display geometry, settings, or solver versions is not promised.

## Explicitly not complete
Full stoichiometric multi-species packets, SPH/XPBD, long-term quantitative astrophysics, exact global energy audit for grid/relabel transitions, detailed life evolution, magnetic fields, autonomous research probes, density-field GPU rendering and adaptive multi-resolution LOD are not included. No unsupported claims of real-device FPS.
The Android emulator and unit checks must pass before this revision is described as ready.
