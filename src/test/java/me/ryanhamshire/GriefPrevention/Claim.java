package me.ryanhamshire.GriefPrevention;

import org.bukkit.event.Event;

import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;

public class Claim {
    public boolean pvpSafe;
    public final Set<UUID> containerTrusted = new HashSet<>();
    public final Set<UUID> buildTrusted = new HashSet<>();

    public Supplier<String> checkPermission(UUID uuid, ClaimPermission permission, Event event) {
        if (permission == ClaimPermission.Build) {
            return buildTrusted.contains(uuid) ? null : () -> "no build trust";
        }
        return permission == ClaimPermission.Container && containerTrusted.contains(uuid) ? null : () -> "no trust";
    }
}
