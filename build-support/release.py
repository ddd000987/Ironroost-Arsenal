#!/usr/bin/env python3
"""Releases a version: development builds to members, the final version to everybody.

    release.py status
    release.py member 1.1.0-dev.1 [-- extra Maven arguments]
    release.py open   1.1.0 --public ../Ironroost-Arsenal-public

A version is the plugin, the companion mod and the resource packs together: an annotated tag v<version> in this
(private) repository. A development build (1.1.0-dev.1, 1.1.0-dev.2...) is only for members until its final version
(1.1.0) or a higher one is released. A version without -dev, patches included, is free for everybody at once. `open`
only commits and tags in the local clone of the public repository: nothing here pushes or uploads. The public history
gets one commit for each final version and never sees this repository's commits. See "Releases" in CONTRIBUTING.md.
"""
import argparse
import json
import os
import re
import shutil
import subprocess
import sys
import zipfile
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
VERSION = re.compile(r"(\d+)\.(\d+)\.(\d+)")
DEVELOPMENT = re.compile(r"(\d+\.\d+\.0)-dev\.[1-9]\d*")  # patches are free at once and need none
PACKS = (("resourcepack", "modern"), ("resourcepack-vanilla", "vanilla"))


class Refused(Exception):
    """Something isn't ready for the release; nothing was changed."""


def need(ok, message):
    if not ok:
        raise Refused(message)


def git(repo, *args, raw=False, stdin=None):
    # autocrlf off: the public clone gets the files byte for byte
    done = subprocess.run(["git", "-C", str(repo), "-c", "core.autocrlf=false", *args], input=stdin, capture_output=True)
    need(done.returncode == 0, f"git {' '.join(args)}: {done.stderr.decode(errors='replace').strip()}")
    return done.stdout if raw else done.stdout.decode("utf8").strip()


def has_ref(repo, ref):
    return subprocess.run(["git", "-C", str(repo), "rev-parse", "-q", "--verify", ref], capture_output=True).returncode == 0


def opened_by(root, build):
    """The final version whose release makes a development build free, or None while there is none."""
    def key(version):
        return tuple(map(int, version.split(".")))
    planned = key(DEVELOPMENT.fullmatch(build)[1])
    finals = [tag[1:] for tag in git(root, "tag", "-l", "v*").splitlines()
              if VERSION.fullmatch(tag[1:]) and git(root, "cat-file", "-t", f"refs/tags/{tag}") == "tag"]
    return min((v for v in finals if key(v) >= planned), key=key, default=None)


def check_version(root, version):
    """The tag is there, is annotated, and the plugin and the mod in it carry its version."""
    need(VERSION.fullmatch(version) or DEVELOPMENT.fullmatch(version), f"{version} isn't a version like 1.1.0 or 1.1.0-dev.1")
    tag = f"v{version}"
    need(has_ref(root, f"refs/tags/{tag}"), f"there is no tag {tag}: git tag -a {tag} -m \"Ironroost-Arsenal {version}\"")
    need(git(root, "cat-file", "-t", f"refs/tags/{tag}") == "tag", f"{tag} must be an annotated tag (git tag -a)")
    pom = re.search(r"<version>([^<]+)", git(root, "show", f"{tag}:pom.xml"))[1]
    need(pom == version, f"pom.xml in {tag} says {pom}")
    mod = re.search(r"(?m)^mod_version=(\S+)", git(root, "show", f"{tag}:companion-fabric/gradle.properties"))[1]
    need(mod == version, f"companion-fabric/gradle.properties in {tag} says {mod}")
    return tag


def check_public(root, public):
    need((public / ".git").exists(), f"{public} isn't a git clone")
    need(public.resolve() != Path(root).resolve(), "that is the private repository")
    need(not git(public, "status", "--porcelain"), f"{public} has uncommitted changes")
    # the private history must never be in the public clone
    first = git(root, "rev-list", "--max-parents=0", "HEAD").splitlines()[0]
    need(not has_ref(public, first + "^{commit}"), f"{public} holds this repository's private history")


def member(root, version, maven_args):
    """The plugin and the companion mod of a development build, for members; the resource packs are in both."""
    root = Path(root)
    tag = check_version(root, version)
    need(DEVELOPMENT.fullmatch(version), f"{version} is free for everybody: build it without the member profile")
    final = opened_by(root, version)
    need(not final, f"{final} is out: members get that version too")
    need(git(root, "rev-parse", "HEAD") == git(root, "rev-parse", tag + "^{commit}"), f"check out {tag} first")
    need(not git(root, "status", "--porcelain"), "there are uncommitted changes")
    maven = tool("MAVEN", "mvn")
    gradle = tool("GRADLE", "gradle")
    powershell = tool("POWERSHELL", "pwsh", "powershell")
    run("Maven", root, maven, "-B", "-q", "clean", "package", "-Pmember", "-Dmaven.test.skip=true", *maven_args)
    mod_folder = root / "companion-fabric"
    run("The export of the packs", root, powershell, "-NoProfile", "-ExecutionPolicy", "Bypass", "-File", mod_folder / "sync-packs.ps1")
    # said outright: org.gradle.java.home in the user's own gradle.properties would win over JAVA_HOME
    java = [f"-Dorg.gradle.java.home={os.environ['JAVA_HOME']}"] if os.environ.get("JAVA_HOME") else []
    run("Gradle", mod_folder, gradle, "-q", "jar", *java)
    jar = root / "target" / f"Ironroost-Arsenal-{version}.jar"
    mod = mod_folder / "build/libs" / f"ironroost-companion-{version}.jar"
    check_member_jars(jar, mod, version)
    print(f"{jar}\n{mod}\nOnly for members until {DEVELOPMENT.fullmatch(version)[1]} is released. Publish neither of them.")


def tool(variable, *names):
    found = next(filter(None, map(shutil.which, [os.environ[variable]] if variable in os.environ else names)), None)
    need(found, f"{names[0]} isn't found; set {variable} to its path")
    return found


def run(what, folder, *command):
    need(subprocess.run([str(c) for c in command], cwd=folder).returncode == 0, f"{what} failed")


def check_member_jars(jar, mod, version):
    need(mod.is_file(), f"{mod} wasn't built")
    with zipfile.ZipFile(jar) as plugin, zipfile.ZipFile(mod) as companion:
        for z, others in ((plugin, ("LICENSE", "NOTICE", "licenses/WeaponMechanics-MIT.txt", "licenses/MechanicsCore-MIT.txt")),
                          (companion, ("LICENSE_ironroost-companion", "NOTICE_ironroost-companion"))):
            name = Path(z.filename).name
            for file in ("MEMBER-LICENSE.txt", *others):
                need(file in z.namelist(), f"{file} is missing in {name}")
            text = z.read("MEMBER-LICENSE.txt").decode("utf8").replace("\r\n", "\n")
            need(f"\nDevelopment build: {version}\n" in text and "${" not in text,
                 f"MEMBER-LICENSE.txt in {name} isn't filled in")
        need(f"\nversion: {version}\n" in plugin.read("plugin.yml").decode("utf8"), "plugin.yml has another version")
        need(json.loads(companion.read("fabric.mod.json"))["version"] == version, "fabric.mod.json has another version")
        there = set(companion.namelist())
        for source, style in PACKS:
            # assets/minecraft is put together when the packs are exported
            files = [f for f in plugin.namelist() if f.startswith(f"{source}/assets/ironroost/") and not f.endswith("/")]
            need(files, f"the plugin has no {style} pack")
            for f in files:
                same = f"resourcepacks/ironroost_{style}/{f[len(source) + 1:]}"
                need(same in there and companion.read(same) == plugin.read(f), f"{same} in the mod isn't the plugin's")


def open_version(root, version, public):
    tag = check_version(root, version)
    need(VERSION.fullmatch(version), f"{version} is a development build, only for members; publish its final version instead")
    check_public(root, public)
    need(not has_ref(public, f"refs/tags/{tag}"), f"{tag} is already in the public repository")
    if has_ref(public, "HEAD"):
        need(git(public, "symbolic-ref", "--short", "HEAD") == "main", f"check out main in {public}")
        # anything merged there since the last version would be lost: it has to come into this repository first
        need(re.search(r"(?m)^v\d", git(public, "tag", "--points-at", "HEAD")),
             "main in the public repository has commits after its last version; bring them into this repository, "
             "release them with a version, and reset the public main to its last version")
    else:
        git(public, "symbolic-ref", "HEAD", "refs/heads/main")
    # only the files' own objects go over, never a commit, so the public files are exactly the tag's
    tree = git(root, "rev-parse", tag + "^{tree}")
    git(public, "index-pack", "--stdin", stdin=git(root, "pack-objects", "--revs", "--stdout", "-q", raw=True, stdin=tree.encode() + b"\n"))
    title = f"Ironroost-Arsenal {version}"
    parent = ["-p", "HEAD"] if has_ref(public, "HEAD") else []
    made = git(public, "commit-tree", tree, *parent, "-m", title, "-m", f"What is new: docs/release-notes/{version}.md")
    git(public, "reset", "-q", "--hard", made)
    git(public, "tag", "-a", tag, "-m", title)
    print(f"Committed. When you are ready: git -C \"{public}\" push origin main {tag}")


def status(root):
    for tag in git(root, "tag", "-l", "v*", "--sort=v:refname").splitlines():
        version = tag[1:]
        try:
            check_version(root, version)
            only_members = DEVELOPMENT.fullmatch(version) and not opened_by(root, version)
            print(f"{version}: {'only for members' if only_members else 'free for everybody'}")
        except Refused as e:
            print(f"{version}: {e}")


def main(argv):
    extra = []
    if "--" in argv:
        extra = argv[argv.index("--") + 1:]
        argv = argv[:argv.index("--")]
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    commands = parser.add_subparsers(dest="command", required=True)
    commands.add_parser("status", help="the versions and who they are for")
    commands.add_parser("member", help="build the plugin and the mod of a development build").add_argument("version")
    sub = commands.add_parser("open", help="commit a final version to the public clone")
    sub.add_argument("version")
    sub.add_argument("--public", type=Path, required=True, help="a local clone of the public repository")
    args = parser.parse_args(argv)
    try:
        if args.command == "status":
            status(ROOT)
        elif args.command == "member":
            member(ROOT, args.version, extra)
        else:
            open_version(ROOT, args.version, args.public)
    except Refused as e:
        sys.exit(f"Not released: {e}")


if __name__ == "__main__":
    main(sys.argv[1:])
