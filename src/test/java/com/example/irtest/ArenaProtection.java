package com.example.irtest;

import org.bukkit.Location;
import org.bukkit.entity.LivingEntity;
import tw.sunlittown.ironroost.api.ProtectionProvider;

import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;

/**
 * A stand-in for an arena or claim plugin's protection: no PvP, building or region rules of its own outside what it is
 * told here, and a clan whose members are friends.
 */
public final class ArenaProtection implements ProtectionProvider {

    final String name;
    /** Where players can't fight and nothing may be built. */
    Predicate<Location> safe = at -> false;
    /** Where the region {@code Arena} is. */
    Predicate<Location> arena = at -> false;
    final Set<UUID> pets = new HashSet<>();
    final Set<UUID> clan = new HashSet<>();
    /** The plugin's data is broken: every question throws. */
    boolean broken;

    public ArenaProtection(String name) {
        this.name = name;
    }

    private void check() {
        if (broken) {
            throw new IllegalStateException("the arena data is broken");
        }
    }

    @Override
    public String name() {
        return name;
    }

    @Override
    public Answer pvp(UUID owner, Location at) {
        check();
        return safe.test(at) ? Answer.DENY : Answer.ALLOW;
    }

    @Override
    public Answer harmAnimal(UUID owner, LivingEntity animal) {
        check();
        return pets.contains(animal.getUniqueId()) ? Answer.DENY : Answer.ALLOW;
    }

    @Override
    public Answer build(UUID player, Location at) {
        check();
        return safe.test(at) ? Answer.DENY : Answer.ALLOW;
    }

    @Override
    public Set<String> regionIds(Location at) {
        check();
        return arena.test(at) ? Set.of("Arena") : Set.of();
    }

    @Override
    public Relation relation(UUID a, UUID b) {
        check();
        return clan.contains(a) && clan.contains(b) ? Relation.SAME_TOWN : Relation.NONE;
    }
}
