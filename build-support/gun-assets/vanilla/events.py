"""Use the client's sound events. Keep clear of the server's muted fallback set."""
SHOTS = {
    'pistol': ('item.crossbow.shoot', 1.28),
    'revolver': ('block.dispenser.launch', .78),
    'rifle': ('item.crossbow.shoot', .95),
    'smg': ('entity.arrow.shoot', 1.37),
    'marksman-rifle': ('item.crossbow.shoot', .79),
    'sniper': ('item.trident.throw', .66),
    'shotgun': ('entity.generic.explode', 1.32),
    'lmg': ('block.dispenser.launch', .93),
    'rocket-launcher': ('entity.firework_rocket.launch', .89),
    'guided-launcher': ('entity.breeze.shoot', .6),
}
UNITS = {
    'rapid': ('block.dispenser.launch', 1.17),
    'machine_gun': ('entity.arrow.shoot', 1.08),
    'anti_air': ('entity.firework_rocket.blast', .5),
    'siege': ('entity.generic.explode', .62),
    'mortar': ('entity.firework_rocket.launch', .7),
    'healing': ('block.amethyst_block.chime', 1.26),
    'freeze': ('block.glass.break', .83),
    'laser': ('block.beacon.activate', 1.65),
    'faf_missile': ('entity.firework_rocket.launch', 1.22),
    'shield_generator': ('block.beacon.power_select', 1.12),
}
OTHER = {
    'empty': ('block.dispenser.fail', 1.18),
    'reload-start': ('item.crossbow.loading_start', .97),
    'reload-finish': ('item.crossbow.loading_end', 1.06),
    'throw': ('entity.snowball.throw', .8),
    'explode': ('entity.generic.explode', .95),
    'hit': ('entity.generic.explode', 1.15),
    'gun.flashbang.explode': ('entity.firework_rocket.blast', 1.55),
    'gun.airstrike.explode': ('entity.generic.explode', .67),
    'gun.cluster-grenade.explode': ('entity.firework_rocket.large_blast', .73),
    'gun.emp-grenade.explode': ('entity.warden.sonic_boom', 1.7),
    'unit.shutdown': ('block.beacon.deactivate', 1.5),
    'unit.restart': ('block.beacon.activate', 1.6),
    'unit.anti_air.shoot.stop': ('entity.firework_rocket.blast_far', .5),
    'unit.healing.hit': ('block.amethyst_block.hit', 1.35),
    'unit.freeze.hit': ('block.glass.break', 1.27),
    'unit.laser.hit': ('block.amethyst_block.break', 1.45),
    'feedback.hit': ('entity.arrow.hit_player', .94),
    'feedback.headshot': ('entity.arrow.hit_player', 1.44),
    'feedback.kill': ('entity.experience_orb.pickup', 1.23),
    'mechanism.equip': ('item.armor.equip_iron', 1.05),
    'mechanism.open': ('block.iron_trapdoor.open', 1.21),
    'mechanism.close': ('block.iron_trapdoor.close', 1.13),
    'pilot.start': ('block.beacon.power_select', 1.4),
    'pilot.stop': ('block.beacon.deactivate', 1.7),
    'pilot.lock': ('block.note_block.bell', 1.5),
    'pilot.unlock': ('block.note_block.bell', .8),
    'pilot.alert': ('block.note_block.pling', .75),
}
# The menus, the shop, a drone coming and going and the controller: the sounds and volumes MenuSounds and config.yml have
# for players without a pack, and what RotorHum has
QUIET = {
    'menu.open': ('block.note_block.chime', .25, 1.6),
    'menu.close': ('block.note_block.chime', .2, .9),
    'menu.click': ('ui.button.click', .2, 1.7),
    'menu.back': ('ui.button.click', .2, 1.3),
    'menu.on': ('block.note_block.hat', .4, 1.8),
    'menu.off': ('block.note_block.hat', .4, 1.1),
    'menu.refused': ('block.note_block.bass', .4, .7),
    'menu.purchase': ('entity.experience_orb.pickup', .5, 1),
    'controller.mark': ('block.note_block.pling', .6, 1.2),
    'controller.recall': ('block.note_block.chime', .6, 1),
    'controller.lock': ('block.note_block.bit', .6, 1.6),
    'controller.return': ('block.note_block.chime', .6, 1),
    'controller.refused': ('block.note_block.bass', .6, .8),
    'drone.out': ('block.beacon.activate', .5, 1.7),
    'drone.away': ('block.beacon.deactivate', .5, 1.7),
    'rotor.hum': ('block.beacon.ambient', .55, 1.35),
}


# Only a style with a hum of its own plays these; the client wants a sound for every event, at more than no volume.
SILENT = ('unit.healing.loop.', 'unit.healing.stop', 'rotor.')


# The rivet set fires with compressed air: a soft puff, a little different each time.
PUFF = ('entity.breeze.shoot', .44, 1.7, 1.79, 1.88)
RIVET = {
    'gun.rivet-gun.shoot': PUFF,
    'unit.rivet.shoot': PUFF,
    'gun.rivet-gun.empty': ('block.dispenser.fail', .32, 1.48),
    'gun.rivet-gun.reload-start': ('item.crossbow.loading_start', .39, 1.21),
    'gun.rivet-gun.reload-finish': ('item.crossbow.loading_end', .36, 1.36),
}

# The guided launcher's motor, its beeps and the alarm of the player it locks on to. The rest sounds as the other launcher.
GUIDED = {'gun.guided-launcher.'+key: value for key, value in {
    'ignite': ('entity.firework_rocket.launch', .7, .7),
    'lock-tick': ('block.note_block.bit', .5, 1.4),
    'locked': ('block.note_block.pling', .6, 2),
    'lock-lost': ('block.note_block.bass', .5, .9),
    'switch-mode': ('ui.button.click', .25, 1.5),
    'lock-warning': ('block.note_block.didgeridoo', .6, 1.7),
}.items()}


def sounds(keys):
    result = {}
    for key in keys:
        if key in (tuned := RIVET | QUIET | GUIDED):
            event, volume, *pitches = tuned[key]
            result[key] = dict(sounds=[dict(type='event', name='minecraft:'+event, pitch=p, volume=volume) for p in pitches])
            continue
        if key.startswith(SILENT):
            result[key] = dict(sounds=[dict(type='event', name='minecraft:block.amethyst_block.hit', pitch=1, volume=.001)])
            continue
        *prefix, action = key.split('.')
        rise = 0
        if action.isdigit():                    # the pieces of the anti-air gun's growl
            rise = min(int(action)-1, 5)/5
            *prefix, action = prefix
        if action == 'shoot':
            event, pitch = (SHOTS if prefix[0]=='gun' else UNITS)[prefix[1]]
            pitch = round(pitch+.12*rise, 3)
        else:
            event, pitch = OTHER[key] if key in OTHER else OTHER[action]
        volume = .46 if action in ('hit','shoot') else .68
        if action == 'explode' or event == 'entity.generic.explode':
            volume = .38
        if key.startswith('unit.anti_air.shoot.'):
            volume = .21                        # the server plays these pieces louder (UnitSounds.GROWL_VOLUME)
        if key.startswith('pilot.'):
            volume = .3                         # for one pair of ears, and the alert comes again and again
        result[key] = dict(sounds=[dict(type='event', name='minecraft:'+event,
                                        pitch=pitch, volume=volume)])
    return result
