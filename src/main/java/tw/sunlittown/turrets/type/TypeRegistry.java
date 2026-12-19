package tw.sunlittown.turrets.type;

import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/** All loaded turret types, by id (lower case). */
public final class TypeRegistry {

    private final Map<String, TurretType> types = new LinkedHashMap<>();

    public void replaceAll(Map<String, TurretType> loaded) {
        types.clear();
        types.putAll(loaded);
    }

    public TurretType get(String id) {
        return id == null ? null : types.get(id.toLowerCase(Locale.ROOT));
    }

    public Collection<TurretType> all() {
        return Collections.unmodifiableCollection(types.values());
    }

    public Collection<String> ids() {
        return Collections.unmodifiableCollection(types.keySet());
    }
}
