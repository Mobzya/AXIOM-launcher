# AXIOM 0.28 Continuum Beta 3

Developed from the verified 0.28 Beta 2 revision 6ba2140 (CI #332, unit/lint and Android emulator passed). Recovery branch archive/continuum-028-beta2-tested. No 0.30/0.31 engine dependency.

## Added
- Bounded density-kernel fluid pressure, central artificial viscosity, energy transfer from heat to relative motion.
- Composition mass fractions and partial H/O, methane, carbon, iron, nickel, sulfur reactions and ammonia decomposition. Opaque mineral mixtures retain their IDs; compact merger/accretion preserves composition.
- Body composition in observation UI.
- Habitat estimates from measured water, metal, temperature, spin and radiation. Qualitative dynamo shielding reduces effective exposure; abstract biomass, diversity, adaptation and extinction. No claim of realistic biology.
- Lightweight information-layer research probes with finite fuel, gravity, destination observation, loss at open boundary. Autonomous launches from developed colonies; their engineering resources are abstract, not physical mass.
- Optional density/heat/gravity/magnetic maps on 48x48 CPU grid, single Canvas texture composited by Android. Relative colors. No actual GPU solver.
- Lower glow and display-update budget during expensive steps, pauses avoid high-frequency worker polling. No particle removal for quality changes.
- Archive format 6 reads formats 1–5, retains composition, ecology, probes, readings and rewind states.
- New regression tests for momentum/heat, molecular ratios, composition after accretion, habitat and probe measurements, maps.

## Limits
Fluid model is SPH-inspired, not fully normalized SPH/EOS with convergence validation. Mixed phases, heat capacities, solid bonds/XPBD and detailed mineral elemental formulas remain incomplete. Magnetic field is a dipole-inspired proxy, not MHD. Biosphere uses abstract adaptation, not species-level natural selection. No conservative physical LOD, GPU compute, exact global energy closure, or device-specific performance guarantee. Do not label Beta 3 as fully tested until its own CI passes.
