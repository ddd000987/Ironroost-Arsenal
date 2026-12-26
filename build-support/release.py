#!/usr/bin/env python3
"""Releases a version: to supporters first, to everybody when the next one is out, at most OPEN_AFTER_DAYS later. See "Releases" in CONTRIBUTING.md.

    release.py status
    release.py supporter 1.1.0 [-- extra Maven arguments]
    release.py companion 1.1.0 --public ../Ironroost-Arsenal-public
    release.py open      1.1.0 --public ../Ironroost-Arsenal-public

A version is an annotated tag v<version> in this (private) repository. It opens on the day (UTC) the next version is
tagged (1.1.0 when 1.2.0 or 2.0.0 comes out), or OPEN_AFTER_DAYS after its own tag if that is earlier. A patch opens with the version it fixes: 1.1.1 on the day
of 1.1.0, or at once when that day has come. The commands for the public repository only commit and
tag in that local clone: nothing here pushes or uploads. The public history gets one commit for each version and
never sees this repository's commits.
"""
import argparse
import datetime
import io
import os
import re
import shutil
import subprocess
import sys
import tarfile
import zipfile
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
OPEN_AFTER_DAYS = 90
FREE_FROM_THE_START = {"1.0.0"}  # no supporter build
COMPANION_BRANCH = "companion"
COMPANION_PATHS = ["LICENSE", "NOTICE", "companion-fabric",
                   "src/main/java/tw/sunlittown/ironroost/companion/CompanionProtocol.java"]
GENERATED = "companion-fabric/src/main/generated"
COMPANION_README = """# Ironroost-Arsenal companion mod

The source of the companion mod and the built resource packs in it, for each version, from the day of its release.
Build it with `gradle build` in `companion-fabric/` (JDK 25 or newer, Gradle 9.8 or newer).
The plugin's source is on the `main` branch.

License: GPL-3.0-or-later, with the additional terms in [NOTICE](NOTICE).
"""


class Refused(Exception):
    """Something isn't ready for the release; nothing was changed."""


def need(ok, message):
    if not ok:
        raise Refused(message)


def git(repo, *args, raw=False, stdin=None):
    # autocrlf off: on Windows, files would come out of the archive with other line ends
    done = subprocess.run(["git", "-C", str(repo), "-c", "core.autocrlf=false", *args], input=stdin, capture_output=True)
    need(done.returncode == 0, f"git {' '.join(args)}: {done.stderr.decode(errors='replace').strip()}")
    return done.stdout if raw else done.stdout.decode("utf8").strip()


def has_ref(repo, ref):
    return subprocess.run(["git", "-C", str(repo), "rev-parse", "-q", "--verify", ref], capture_output=True).returncode == 0


def tag_day(root, version):
    seconds = git(root, "for-each-ref", "--format=%(taggerdate:unix)", f"refs/tags/v{version}")
    need(seconds, f"there is no annotated tag v{version}")
    return datetime.datetime.fromtimestamp(int(seconds), datetime.timezone.utc).date()


def next_day(root, version):
    """The day of the first later version that isn't a patch, or None while there is none."""
    def key(v):
        return tuple(map(int, v.split(".")))
    later = [tag[1:] for tag in git(root, "tag", "-l", "v*").splitlines()
             if re.fullmatch(r"v\d+\.\d+\.0", tag) and key(tag[1:]) > key(version)
             and git(root, "cat-file", "-t", f"refs/tags/{tag}") == "tag"]
    return min((tag_day(root, v) for v in later), default=None)


def open_date(root, version):
    """The day the version opens, or None when it is free from the start."""
    fixed = version.rsplit(".", 1)[0] + ".0"  # the version a patch fixes; for x.y.0 the version itself
    if fixed in FREE_FROM_THE_START:
        return None
    day = tag_day(root, fixed) + datetime.timedelta(OPEN_AFTER_DAYS)
    day = min(day, next_day(root, version) or day)
    return None if tag_day(root, version) >= day else day


def newest_patch(root, version):
    line = version.rsplit(".", 1)[0]
    return max((int(t.rsplit(".", 1)[1]) for t in git(root, "tag", "-l", f"v{line}.*").splitlines()
                if re.fullmatch(rf"v{re.escape(line)}\.\d+", t)), default=0)


def check_version(root, version):
    """The tag is there, is annotated, and the plugin and the mod in it carry its version."""
    need(re.fullmatch(r"\d+\.\d+\.\d+", version), f"{version} isn't a version like 1.1.0")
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


def unpack(archive, folder):
    with tarfile.open(fileobj=io.BytesIO(archive)) as tar:
        tar.extractall(folder, filter="data")


def clear(public):
    """Removes the files of the commit checked out in the (clean) public clone."""
    if git(public, "ls-files"):
        git(public, "rm", "-rq", ".")


def commit(public, title, body, tag):
    git(public, "commit", "-q", "-m", title, "-m", body)
    git(public, "tag", "-a", tag, "-m", title)


def supporter(root, version, maven_args):
    tag = check_version(root, version)
    need(open_date(root, version), f"{version} is free from the start: build it without the supporter profile")
    need(git(root, "rev-parse", "HEAD") == git(root, "rev-parse", tag + "^{commit}"), f"check out {tag} first")
    need(not git(root, "status", "--porcelain"), "there are uncommitted changes")
    day = open_date(root, version).isoformat()
    maven = shutil.which(os.environ.get("MAVEN", "mvn"))
    need(maven, "Maven isn't found; set MAVEN to its path")
    built = subprocess.run([maven, "-B", "-q", "clean", "package", "-Psupporter", f"-Dopen.date={day}",
                            "-Dmaven.test.skip=true", *maven_args], cwd=root)
    need(built.returncode == 0, "Maven failed")
    jar = Path(root) / "target" / f"Ironroost-Arsenal-{version}-supporter.jar"
    check_supporter_jar(jar, version, day)
    print(f"{jar}\nOnly for supporters until the next version, {day} at the latest. The companion mod goes public today: release.py companion {version}")


def check_supporter_jar(jar, version, day):
    with zipfile.ZipFile(jar) as z:
        names = set(z.namelist())
        for name in ("LICENSE", "NOTICE", "SUPPORTER-LICENSE.txt", "licenses/WeaponMechanics-MIT.txt", "licenses/MechanicsCore-MIT.txt"):
            need(name in names, f"{name} is missing in {jar.name}")
        text = z.read("SUPPORTER-LICENSE.txt").decode("utf8")
        need(f"Version of the plugin: {version}\n" in text and f"Open date: {day}\n" in text and "${" not in text,
             "SUPPORTER-LICENSE.txt isn't filled in")
        need(f"\nversion: {version}-supporter\n" in z.read("plugin.yml").decode("utf8"), "plugin.yml has another version")


def companion(root, version, public):
    """The mod and the packs are for players, so their source is public from the first day, on a branch of its own."""
    tag = check_version(root, version)
    check_public(root, public)
    name = f"companion-v{version}"
    need(not has_ref(public, f"refs/tags/{name}"), f"{name} is already in the public repository")
    generated = Path(root) / GENERATED
    check_packs(root, tag, generated)
    back = git(public, "symbolic-ref", "--short", "HEAD")
    if has_ref(public, f"refs/heads/{COMPANION_BRANCH}"):
        git(public, "switch", "-q", COMPANION_BRANCH)
    else:
        git(public, "switch", "-q", "--orphan", COMPANION_BRANCH)
    clear(public)
    unpack(git(root, "archive", tag, *COMPANION_PATHS, raw=True), public)
    shutil.copytree(generated, public / GENERATED, dirs_exist_ok=True)
    (public / "README.md").write_text(COMPANION_README, encoding="utf8", newline="\n")
    git(public, "add", "-Af")
    commit(public, f"Companion mod {version}", f"The companion mod and the resource packs of Ironroost-Arsenal {version}.", name)
    git(public, "switch", "-q", *([] if has_ref(public, f"refs/heads/{back}") else ["--orphan"]), back)
    print(f"Committed. When you are ready: git -C \"{public}\" push origin {COMPANION_BRANCH} {name}")


def check_packs(root, tag, generated):
    """The exported packs aren't in git: make sure they are the ones of this version."""
    need(generated.is_dir(), "export the packs first (companion-fabric/sync-packs.ps1)")
    for source, style in (("resourcepack", "modern"), ("resourcepack-vanilla", "vanilla")):
        folder = f"src/main/resources/{source}/assets/ironroost"
        with tarfile.open(fileobj=io.BytesIO(git(root, "archive", f"{tag}:{folder}", raw=True))) as tar:
            for f in filter(tarfile.TarInfo.isfile, tar.getmembers()):
                there = generated / "resourcepacks" / f"ironroost_{style}" / "assets/ironroost" / f.name
                need(there.is_file() and there.read_bytes() == tar.extractfile(f).read(),
                     f"{style}/{f.name} isn't the one in {tag}: build {tag} and export the packs again")


def open_version(root, version, public, today=None):
    tag = check_version(root, version)
    day = open_date(root, version)
    today = today or datetime.datetime.now(datetime.timezone.utc).date()
    need(day is None or today >= day, f"{version} opens on {day}")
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
    line, patch = version.rsplit(".", 1)
    newest = newest_patch(root, version)
    if newest > int(patch):
        print(f"{line}.{newest} fixes this version: open it too before you push, and offer only its jar")


def status(root):
    for tag in git(root, "tag", "-l", "v*", "--sort=v:refname").splitlines():
        version = tag[1:]
        try:
            check_version(root, version)
            print(f"{version}: {open_date(root, version) or 'free from the start'}")
        except Refused as e:
            print(f"{version}: {e}")


def main(argv):
    extra = []
    if "--" in argv:
        extra = argv[argv.index("--") + 1:]
        argv = argv[:argv.index("--")]
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    commands = parser.add_subparsers(dest="command", required=True)
    commands.add_parser("status", help="the versions and their open dates")
    commands.add_parser("supporter", help="build the jar for supporters").add_argument("version")
    for name, text in (("companion", "commit the mod's source to the public clone"), ("open", "commit an open version to the public clone")):
        sub = commands.add_parser(name, help=text)
        sub.add_argument("version")
        sub.add_argument("--public", type=Path, required=True, help="a local clone of the public repository")
    args = parser.parse_args(argv)
    try:
        if args.command == "status":
            status(ROOT)
        elif args.command == "supporter":
            supporter(ROOT, args.version, extra)
        elif args.command == "companion":
            companion(ROOT, args.version, args.public)
        else:
            open_version(ROOT, args.version, args.public)
    except Refused as e:
        sys.exit(f"Not released: {e}")


if __name__ == "__main__":
    main(sys.argv[1:])
