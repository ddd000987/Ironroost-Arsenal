"""Tests of release.py with small throw-away repositories: python3 -m unittest discover build-support"""
import contextlib
import datetime
import io
import os
import subprocess
import tempfile
import unittest
import zipfile
from pathlib import Path

import release

class ReleaseTest(unittest.TestCase):

    def setUp(self):
        folder = tempfile.TemporaryDirectory()
        self.addCleanup(folder.cleanup)
        self.private, self.public = Path(folder.name, "private"), Path(folder.name, "public")
        for repo in (self.private, self.public):
            subprocess.run(["git", "init", "-q", "-b", "main", str(repo)], check=True)
            for key, value in (("user.name", "Test"), ("user.email", "test@example.invalid"), ("core.autocrlf", "true")):
                release.git(repo, "config", key, value)
        self.write("LICENSE", "gpl")
        self.write("NOTICE", "notice")

    def write(self, name, text):
        path = self.private / name
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_text(text, encoding="utf8", newline="\n")

    def version(self, version, day="2027-01-10", secret="Secret"):
        self.write("pom.xml", f"<version>{version}</version>")
        self.write("companion-fabric/gradle.properties", f"mod_version={version}\n")
        self.write("src/main/java/Plugin.java", f"{secret} {version}")
        release.git(self.private, "add", "-A")
        release.git(self.private, "commit", "-qm", f"private work on {version}")
        when = {**os.environ, "GIT_COMMITTER_DATE": f"{day}T12:00:00+0000"}
        subprocess.run(["git", "-C", str(self.private), "tag", "-am", version, f"v{version}"], check=True, env=when)

    def open(self, version, today):
        with contextlib.redirect_stdout(io.StringIO()):
            release.open_version(self.private, version, self.public, datetime.date.fromisoformat(today))

    def refused(self, words, call, *args):
        with self.assertRaisesRegex(release.Refused, words):
            call(*args)

    def test_a_version_opens_ninety_days_after_its_tag(self):
        self.version("1.1.0")
        self.refused("opens on 2027-04-10", self.open, "1.1.0", "2027-04-09")
        self.assertFalse(release.has_ref(self.public, "HEAD"))
        self.open("1.1.0", "2027-04-10")
        self.assertEqual(release.git(self.private, "rev-parse", "v1.1.0^{tree}"), release.git(self.public, "rev-parse", "main^{tree}"))
        self.refused("already", self.open, "1.1.0", "2027-04-10")

    def test_the_first_version_is_free_and_each_version_is_one_commit(self):
        self.version("1.0.0")
        self.open("1.0.0", "2027-01-10")
        self.version("1.1.0")
        self.open("1.1.0", "2027-06-01")
        self.assertEqual(["Ironroost-Arsenal 1.1.0", "Ironroost-Arsenal 1.0.0"],
                         release.git(self.public, "log", "--format=%s").splitlines())

    def test_a_version_opens_when_the_next_one_comes_out(self):
        self.version("1.1.0")
        self.version("1.1.1", "2027-01-20")
        self.refused("opens on 2027-04-10", self.open, "1.1.0", "2027-02-01")
        self.version("1.2.0", "2027-02-01")
        for version in "1.1.0", "1.1.1":
            self.assertEqual("2027-02-01", release.open_date(self.private, version).isoformat())
            self.open(version, "2027-02-01")
        self.refused("opens on 2027-05-02", self.open, "1.2.0", "2027-02-01")
        self.version("2.0.0", "2027-09-01")
        self.assertEqual("2027-05-02", release.open_date(self.private, "1.2.0").isoformat())

    def test_a_patch_opens_with_the_version_it_fixes(self):
        self.version("1.1.0")
        self.version("1.1.1", "2027-03-01")
        self.assertEqual("2027-04-10", release.open_date(self.private, "1.1.1").isoformat())
        self.refused("opens on 2027-04-10", self.open, "1.1.1", "2027-04-09")
        said = io.StringIO()
        with contextlib.redirect_stdout(said):
            release.open_version(self.private, "1.1.0", self.public, datetime.date(2027, 4, 10))
        self.assertIn("1.1.1 fixes this version", said.getvalue())
        self.open("1.1.1", "2027-04-10")

    def test_a_patch_of_an_open_version_is_free_at_once(self):
        self.version("1.0.0")
        self.version("1.0.1", "2027-02-01")
        self.open("1.0.1", "2027-02-01")
        self.version("1.1.0", "2027-02-02")
        self.version("1.1.1", "2027-08-01")
        self.assertIsNone(release.open_date(self.private, "1.1.1"))
        self.refused("free from the start", release.supporter, self.private, "1.1.1", [])
        self.version("1.2.1")
        self.refused("no annotated tag v1.2.0", self.open, "1.2.1", "2028-01-01")

    def test_nothing_of_a_supporter_version_is_public_before_it_opens(self):
        self.version("1.0.0")
        self.open("1.0.0", "2027-01-10")
        self.version("1.1.0")
        self.refused("opens on", self.open, "1.1.0", "2027-01-11")
        self.assertNotIn("1.1.0", release.git(self.public, "log", "--all", "-p"))
        self.open("1.1.0", "2027-04-10")
        self.assertIn("companion-fabric/gradle.properties", release.git(self.public, "ls-files"))
        self.assertNotIn("private work", release.git(self.public, "log", "--all", "-p"))

    def jars(self, **changed):
        license = "Ironroost\n\nVersion: 1.1.0\nOpen date: 2027-04-10\n"
        plugin = {"LICENSE": "", "NOTICE": "", "SUPPORTER-LICENSE.txt": license, "plugin.yml": "name: x\nversion: 1.1.0-supporter\n",
                  "licenses/WeaponMechanics-MIT.txt": "", "licenses/MechanicsCore-MIT.txt": ""}
        mod = {"LICENSE_ironroost-companion": "", "NOTICE_ironroost-companion": "", "SUPPORTER-LICENSE.txt": license,
               "fabric.mod.json": '{"version": "1.1.0"}'}
        for source, style in release.PACKS:
            plugin[f"{source}/assets/ironroost/a.json"] = style
            mod[f"resourcepacks/ironroost_{style}/assets/ironroost/a.json"] = changed.get(style, style)
        mod["SUPPORTER-LICENSE.txt"] = changed.get("license", license)
        paths = []
        for name, files in (("plugin.jar", plugin), ("mod.jar", mod)):
            paths.append(self.private / name)
            with zipfile.ZipFile(paths[-1], "w") as z:
                for file, text in files.items():
                    z.writestr(file, text)
        return *paths, "1.1.0", "2027-04-10"

    def test_the_plugin_and_the_mod_for_supporters_belong_together(self):
        release.check_supporter_jars(*self.jars())
        self.refused("isn't the plugin's", release.check_supporter_jars, *self.jars(modern="old"))
        self.refused("mod.jar isn't filled in", release.check_supporter_jars, *self.jars(license="${open.date}"))

    def test_the_private_history_is_kept_out_and_merged_work_is_not_lost(self):
        self.version("1.0.0")
        self.open("1.0.0", "2027-01-10")
        release.git(self.public, "commit", "-q", "--allow-empty", "-m", "a merged pull request")
        self.version("1.1.0")
        self.refused("after its last version", self.open, "1.1.0", "2027-06-01")
        release.git(self.public, "fetch", "-q", str(self.private), "main")
        self.refused("private history", self.open, "1.1.0", "2027-06-01")

    def test_the_tag_must_be_annotated_and_carry_the_version(self):
        self.version("1.1.0")
        release.git(self.private, "tag", "v1.3.0")
        self.refused("annotated", self.open, "1.3.0", "2028-01-01")
        release.git(self.private, "tag", "-am", "x", "v1.4.0")
        self.refused("pom.xml", self.open, "1.4.0", "2028-01-01")
        self.refused("no tag", self.open, "1.5.0", "2028-01-01")


if __name__ == "__main__":
    unittest.main()
