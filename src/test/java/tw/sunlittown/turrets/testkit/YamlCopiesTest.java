package tw.sunlittown.turrets.testkit;

import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

class YamlCopiesTest {

    @Test
    void aCopyOfEveryBundledFileIsWhatTheServerReads() throws Exception {
        List<Path> files;
        try (Stream<Path> all = Files.walk(Path.of("src/main/resources"))) {
            files = all.filter(p -> p.toString().endsWith(".yml")).toList();
        }
        assertTrue(files.size() > 30, "found " + files.size());
        for (Path p : files) {
            String text = Files.readString(p);
            YamlConfiguration read = YamlCopies.parse(text);
            YamlConfiguration copy = YamlCopies.of(text);
            assertEquals(read.getKeys(true).stream().toList(), copy.getKeys(true).stream().toList(), p + ": keys, in order");
            for (String key : read.getKeys(true)) {
                assertEquals(read.isConfigurationSection(key), copy.isConfigurationSection(key), p + " " + key);
                if (!read.isConfigurationSection(key)) {
                    assertEquals(read.get(key), copy.get(key), p + " " + key);
                }
            }
            assertEquals(read.saveToString(), copy.saveToString(), p + ": as saved, with its comments");
        }
    }

    @Test
    void changingACopyChangesNoOther() throws Exception {
        String text = "a: {b: 1, list: [1, {c: 2}]}\n";
        YamlConfiguration first = YamlCopies.of(text);
        first.set("a.b", 5);
        first.set("a.new", true);
        @SuppressWarnings("unchecked")
        List<Object> list = (List<Object>) first.getList("a.list");
        list.clear();
        assertEquals(YamlCopies.parse(text).saveToString(), YamlCopies.of(text).saveToString());
    }
}
