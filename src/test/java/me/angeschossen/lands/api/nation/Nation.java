package me.angeschossen.lands.api.nation;

import me.angeschossen.lands.api.land.Land;

import java.util.Collection;

public interface Nation {
    Collection<? extends Land> getLands();
}
