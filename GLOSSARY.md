# WFMedical

Per-limb wounds, bleeding, pain, drugs and treatment for players and the bodies they leave behind.

## Language

**Medical body**:
A player or **Persistent body** that carries medical data.
_Avoid_: subject, patient, target

**Persistent body**:
The body a logged-out player leaves in the world, still hittable and treatable.
_Avoid_: offline player, corpse

**Eligibility**:
Whether a hit, tick, treatment action, substance or stress step applies to a given **Medical body**. Single module `body.api.Eligibility`.
_Avoid_: exemption, immunity check, guard

**Hit outcome**:
What one resolved hit does to a **Medical body**: wounds, and any transition to **Downed** or dead. Single module `damage.api.HitOutcomes`; seam `HitBody` (online player, **Persistent body**).
_Avoid_: hurt result, damage result

**Downed**:
A **Medical body** that is unconscious or incapacitated but not yet dead.
_Avoid_: knocked out, KO

**Medical tick**:
One periodic advance of a **Medical body**: bleeding, regeneration, stress, trauma and downed timers. Function `MedicalTick.run` returns a **Tick result**; `MedicalEngine` applies it.
_Avoid_: engine step, update

**Tick result**:
What one **Medical tick** asks the entity edge to do: new stats, dirty-before-settle flag, sync flag, downed-broadcast change, ordered effects, **Kill hits**.
_Avoid_: tick output, engine result

**Kill hit**:
Engine-issued lethal hit (bleed-out, overdose, give-up, asphyxia); bypasses armour.
_Avoid_: death damage, finisher

**Command root**:
The `/wfmedical` command tree; each system contributes its own subcommands in priority order.
_Avoid_: command registry, subcommand hook

**Test setup**:
Operator-driven state change that no gameplay path produces (force **Downed**, set blood, inject a drug), applied through the owning system so invariants hold.
_Avoid_: cheat, debug write, raw setter
