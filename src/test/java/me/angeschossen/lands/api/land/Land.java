package me.angeschossen.lands.api.land;

import me.angeschossen.lands.api.memberholder.MemberHolder;
import me.angeschossen.lands.api.nation.Nation;

public interface Land extends MemberHolder {
    Nation getNation();
}
