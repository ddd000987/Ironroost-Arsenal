# Ironroost audiovisual roadmap

Read the [design and test guide](visual-guidelines.md) before implementing a slice. Record results in the [progress log](visual-progress.md). Each row is a separate stopping point. Split large rows by asset or behavior before editing. Keep gameplay, existing server settings and economy stable.

| Phase | Deliverable | Check before moving on |
| --- | --- | --- |
| P00-A | Compatibility review and art direction | Record risks and define mixed-client checks |
| P00-B | Pack status regression tests | Isolate two listeners, unknown status and reconnect |
| P01 | Shared sound selection, first on a rifle | Verify one audible cue per listener and fallback on missing entries |
| P02 | Original pistol, rifle and SMG clips | Identify each by its single shot and short burst |
| P03 | Remaining firearm and launcher clips | Distinguish marksman rifle from LMG at equal volume |
| P04 | Equip, empty, action and reload sounds | Interrupt reload without a late completion cue |
| P05 | Turret and drone sounds | Check two simultaneous units and a nearby shooter |
| P06 | Hit, headshot and kill feedback | Avoid stacked confirmations for one hit |
| P07 | Turret item mapping and base dimensions | Prototype burst head with a working crossbow fallback |
| P08 | Burst and siege heads | Match muzzle to tracer at three elevations |
| P09 | Healing and slowness heads | Distinguish aid from control without sound |
| P10 | Turret motion and damage | Check tracking, rest pose and cleanup on removal |
| P11 | Drone model mapping and flight pivot | Preserve head skin and gameplay hitbox |
| P12 | Machine gun and rocket drones | Distinguish barrel from launch pods at range |
| P13 | Homing missile and mortar drones | Show tracking versus high arc |
| P14 | Laser, lightning and flame drones | Keep each attack readable in a crowd |
| P15 | Healing, shield and teleport drones | Distinguish destination, protection and healing |
| P16 | Flight, damage and destruction | Verify no orphan displays after despawn or unload |
| P17 | Handheld model details, one family per pass | Check aim, sprint, reload, empty and offhand views |
| P18 | Muzzle, smoke, casing and tracer effects | Keep aim clear under sustained fire |
| P19 | Surface impacts and explosions | Verify visible impact point and unchanged damage |
| P20 | Performance and release checks | Compare a fixed scene before and after, run full suite and paired clients |

Art direction, models, textures, audio assets and acceptance review stay with the lead. Delegate scoped Java, integration and test work to agy. Keep changes local and record any untested behavior explicitly.
