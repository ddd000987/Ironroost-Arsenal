package me.angeschossen.lands.api.memberholder;

import java.util.UUID;

public interface MemberHolder {
    boolean isTrusted(UUID uuid);
}
