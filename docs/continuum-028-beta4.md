# AXIOM 0.28 Continuum Beta 4 — stability

Feedback on Beta 3: linear particle artifacts, freezing and low frame rate; missing 0.27 appearance and wall controls.

## Physics
- Removed the discontinuous fixed-cell force approximation from the active bound/debris gravity paths. Smooth softened body fields with mass-weighted recoil; softening capped by the original effective material stiffness. Broad reciprocal diffuse-debris field. This is a deliberately simplified two-scale model, not exact N-body self-gravity.
- Retained original KDK integrator, swept contacts, thermal exchange, compact objects, composition, civilizations and probes. Seed lattice has small deterministic jitter. Directional contact budget rotates with tick/ID. Default uses reduced pairwise thermal pressure; experimental density-kernel FluidDynamics stays in source/tests, but is disabled in the active solver until independently validated.
- At 350+ grains one contact/Verlet substep per 1/60s continuous-world tick instead of two; original legacy scenarios retain their original substep behavior. New worlds start with fewer physical packets (existing worlds are not thinned).
- Restored optional edge reflection and independent clock obstacles. With edge walls off, fully off-screen grains escape. Fixed camera; no zoom.

## Performance
- No rolling rewind snapshots for the active world; no history/branch/restore UI. Old archives remain on disk, explicit reset can still save the previous state for safety; no automatic deletion.
- Autosave captures immutable state under a short simulation lock and writes/checksums/fsyncs outside it. Ordering prevents delayed writes from activating a previous world. Same active pointer is not rewritten unnecessarily.
- Reduced material/thermal draw buckets from 8 to 4, costly glow limited by quality, display interpolation remains at device refresh unless explicit reduced-motion option is selected. Physics and draw rate separated.
- Slower nonessential telemetry/biology sampling, shorter optional orbit traces. Contact and gravity timing displayed separately.
- Hourly appearance cycles independent of physics, selectable palette pool, matching accent; existing light/dark scheduled mode retained. Optional external automatic events default off.
- Tests: translation invariance, momentum, open/closed boundaries, no rewind, hourly appearance without reset, save-order safety, finite trajectories and timed solver benchmarks.

## Limits
No device-specific FPS guarantee; Android emulator is not the user's phone. Existing Beta 3 world may already contain distorted arrangements; manual reset is recommended to evaluate new initial geometry but never forced. Scientific maps and chemistry are approximations, as documented in Beta 3.
