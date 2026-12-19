package me.angeschossen.lands.api.land;

import me.angeschossen.lands.api.flags.type.RoleFlag;

import java.util.UUID;

public interface Area {
    boolean hasRoleFlag(UUID playerUUID, RoleFlag flag);
}
