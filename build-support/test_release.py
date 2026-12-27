"""Tests of release.py with small throw-away repositories: python3 -m unittest discover build-support"""
import contextlib
import io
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

    def version(self, version, secret="Secret"):
        self.write("pom.xml", f"<version>{version}</version>")
        self.write("companion-fabric/gradle.properties", f"mod_version={version}\n")
        self.write("src/main/java/Plugin.java", f"{secret} {version}")
        release.git(self.private, "add", "-A")
        release.git(self.private, "commit", "-qm", f"work on {version}")
        release.git(self.private, "tag", "-am", version, f"v{version}")

    def open(self, version):
        with contextlib.redirect_stdout(io.StringIO()):
            release.open_version(self.private, version, self.public)

    def refused(self, words, call, *args):
        with self.assertRaisesRegex(release.Refused, words):
            call(*args)

    def status(self):
        said = io.StringIO()
        with contextlib.redirect_stdout(said):
            release.status(self.private)
        return said.getvalue().splitlines()

    def test_a_final_version_is_free_at_once_and_brings_its_history(self):
        for version in "1.0.0", "1.0.1", "1.1.0":
            self.version(version)
            self.open(version)
            self.assertEqual(release.git(self.private, "rev-parse", f"v{version}", f"v{version}^{{commit}}"),
                             release.git(self.public, "rev-parse", f"v{version}", "main"))
        self.refused("already", self.open, "1.1.0")
        self.refused("free for everybody", release.member, self.private, "1.1.0", [])
        self.assertEqual(["work on 1.1.0", "work on 1.0.1", "work on 1.0.0"],
                         release.git(self.public, "log", "--format=%s").splitlines())

    def test_a_development_build_is_only_for_members_until_its_final_version(self):
        self.version("1.0.0")
        self.version("1.1.0-dev.1")
        self.version("1.0.1")
        self.assertEqual(["1.0.0: free for everybody", "1.0.1: free for everybody", "1.1.0-dev.1: only for members"],
                         sorted(self.status()))
        self.refused("check out v1.1.0-dev.1 first", release.member, self.private, "1.1.0-dev.1", [])
        self.version("1.1.0")
        self.assertIn("1.1.0-dev.1: free for everybody", self.status())
        self.refused("1.1.0 is out", release.member, self.private, "1.1.0-dev.1", [])

    def test_a_higher_final_version_opens_a_development_build_too(self):
        self.version("1.9.0-dev.1")
        self.version("1.10.0")
        self.version("2.0.0")
        self.assertEqual("1.10.0", release.opened_by(self.private, "1.9.0-dev.1"))

    def test_nothing_of_a_development_build_is_public_before_its_final_version(self):
        self.version("1.0.0")
        release.git(self.private, "checkout", "-qb", "dev/1.1.0")
        self.version("1.1.0-dev.1", secret="Unfinished")
        release.git(self.private, "tag", "-am", "x", "old/1.0.0")
        release.git(self.private, "checkout", "-q", "main")
        self.version("1.0.1")
        self.open("1.0.1")
        self.refused("only for members", self.open, "1.1.0-dev.1")
        self.assertNotIn("Unfinished", release.git(self.public, "log", "--all", "-p"))
        self.assertEqual("v1.0.1", release.git(self.public, "tag"))
        self.assertEqual("main", release.git(self.public, "branch", "--format=%(refname:short)"))
        release.git(self.private, "merge", "-q", "-s", "ours", "-m", "too early", "dev/1.1.0")
        self.version("1.0.2")
        self.refused("work on 1.1.0-dev.1 in it", self.open, "1.0.2")
        self.assertEqual("v1.0.1", release.git(self.public, "tag"))
        self.version("1.1.0")
        self.open("1.1.0")
        self.assertIn("work on 1.1.0-dev.1", release.git(self.public, "log", "--format=%s"))

    def test_other_version_names_are_refused(self):
        for version in "1.1", "1.1.0-dev", "1.1.0-dev.0", "1.1.1-dev.1", "1.1.0-supporter":
            self.refused("isn't a version like", self.open, version)

    def jars(self, **changed):
        license = "Ironroost\n\nDevelopment build: 1.1.0-dev.1\n"
        plugin = {"LICENSE": "", "NOTICE": "", "MEMBER-LICENSE.txt": license, "plugin.yml": "name: x\nversion: 1.1.0-dev.1\n",
                  "licenses/WeaponMechanics-MIT.txt": "", "licenses/MechanicsCore-MIT.txt": ""}
        mod = {"LICENSE_ironroost-companion": "", "NOTICE_ironroost-companion": "", "MEMBER-LICENSE.txt": license,
               "fabric.mod.json": '{"version": "1.1.0-dev.1"}'}
        for source, style in release.PACKS:
            plugin[f"{source}/assets/ironroost/a.json"] = style
            mod[f"resourcepacks/ironroost_{style}/assets/ironroost/a.json"] = changed.get(style, style)
            plugin[f"{source}/assets/ironroost/sounds.json"] = '{"shot": {"sounds": ["a"]}, "own": {"replace": false, "sounds": []}}'
            mod[f"resourcepacks/ironroost_{style}/assets/ironroost/sounds.json"] = changed.get(
                "sounds", '{"shot": {"sounds": ["a"], "replace": true}, "own": {"replace": false, "sounds": []}}')
        mod["MEMBER-LICENSE.txt"] = changed.get("license", license)
        paths = []
        for name, files in (("plugin.jar", plugin), ("mod.jar", mod)):
            paths.append(self.private / name)
            with zipfile.ZipFile(paths[-1], "w") as z:
                for file, text in files.items():
                    z.writestr(file, text)
        return *paths, "1.1.0-dev.1"

    def test_the_plugin_and_the_mod_for_members_belong_together(self):
        release.check_member_jars(*self.jars())
        self.refused("isn't the plugin's", release.check_member_jars, *self.jars(modern="old"))
        self.refused("sounds.json in the mod isn't the plugin's", release.check_member_jars,
                     *self.jars(sounds='{"shot": {"sounds": ["b"], "replace": true}, "own": {"replace": false, "sounds": []}}'))
        self.refused("mod.jar isn't filled in", release.check_member_jars, *self.jars(license="${project.version}"))

    def test_work_merged_in_the_public_repository_is_not_lost(self):
        self.version("1.0.0")
        self.open("1.0.0")
        release.git(self.public, "commit", "-q", "--allow-empty", "-m", "a merged pull request")
        self.version("1.1.0")
        self.refused("doesn't have", self.open, "1.1.0")
        release.git(self.private, "fetch", "-q", str(self.public), "main")
        self.refused("doesn't have", self.open, "1.1.0")
        release.git(self.private, "merge", "-q", "-m", "bring it in", "FETCH_HEAD")
        self.version("1.1.1")
        self.open("1.1.1")
        self.assertIn("a merged pull request", release.git(self.public, "log", "--format=%s"))

    def test_the_tag_must_be_annotated_and_carry_the_version(self):
        self.version("1.1.0")
        release.git(self.private, "tag", "v1.3.0")
        self.refused("annotated", self.open, "1.3.0")
        release.git(self.private, "tag", "-am", "x", "v1.4.0")
        self.refused("pom.xml", self.open, "1.4.0")
        self.refused("no tag", self.open, "1.5.0")


if __name__ == "__main__":
    unittest.main()
