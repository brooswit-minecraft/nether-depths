# Publishing Nether Depths to CurseForge

The GitHub release is the original. `.github/workflows/curseforge-publish.yml` can send that same jar
to CurseForge through CurseForge's [official upload API][api]. It is off: there is no CurseForge
project and no token yet, and `distribution.properties` says `curseforge_publishing=disabled`.

Nothing starts it automatically. GitHub releases continue on their own, and none goes to CurseForge by itself.

## Decide first: test commands

The jar still has operator commands that were made for checking the mod: `/netherdepths features`,
`exposedfluids`, `structures`, `fortress`, `spire` (with `spire candidates`) and `portalframe` (with
`portalframe returnpick`). They only read. `/netherdepths portalframe place <unlit|lit>` writes blocks and is
meant for disposable test worlds.
CurseForge's rules, read on December 23, 2026, don't mention such commands. Dynamic Atmosphere moved its own into
a separate test-only mod before listing. Decide the same question here before the first `send`, and don't hide the
commands to get past a review.

## What each run does

| Run | What happens |
| --- | --- |
| `send` off (default) | Checks the GitHub release and prints what would be sent. Doesn't contact CurseForge. |
| `send` on, but publishing is disabled or the run isn't on `main` | Fails and says nothing was sent. |
| `send` on, publishing enabled on `main` | Checks, waits for approval in the `curseforge` environment, checks again, uploads once. |

Checks before anything can be sent:

- The jar is the GitHub release asset, and its sha256 is the one GitHub recorded when it was published. If a
  release also carries a `.sha512` file, that must match too.
- The jar's own `neoforge.mods.toml` says `netherdepths`, the same version, Minecraft `[1.21.1]` and NeoForge.
- The jar sent after approval has the same hash as the one shown before it.

What CurseForge is told:

- **Game versions:** 1.21.1, NeoForge, Client and Server. The run first checks that CurseForge knows each name.
- **Release type:** a full GitHub release is `release`. A GitHub prerelease is `alpha` when its version
  says alpha, otherwise `beta`.
- **Relations:** taken from the jar's required, optional and incompatible mods. Nether Depths needs no other
  mod, so it has none. A jar that names a mod without a verified project in `CURSEFORGE_PROJECTS` can't be sent.
- **Changelog:** the GitHub release notes.
- **Manual release:** always on, so an approved file stays hidden until someone releases it on CurseForge.

A run counts as sent only when CurseForge answers with a file ID. If the answer is lost or unclear, the run
fails, says it doesn't know, and doesn't try again.

## What the API can't do

CurseForge's article describes no way to list a project's files, to name the project behind an ID, or to
read back the hash of an uploaded file. So a person has to check three things on CurseForge:

1. the project ID, before it is written into `distribution.properties`;
2. that the version isn't already on the project's Files page, before `send`;
3. that the file downloaded from CurseForge has the same sha256, before releasing it there.

The article also mentions no limited permissions for tokens. Treat a token as able to upload to every
project its account can. The `curseforge` environment below is what limits it here.

## Setup, once the listing is approved

These steps belong to the account's owner, not to the coding agent.

1. Settle the test commands above, and release the version to list on GitHub.
2. On CurseForge, with the author account that will own the mod, read and accept the author terms and
   create the Minecraft mod project. `README.md` can be the starting text. The project needs a picture of
   at least 400 by 400 pixels.
3. Copy the project ID and the slug from the project's own page.
4. In this repository's settings, create an environment named `curseforge`. Add yourself as required
   reviewer and allow only the `main` branch. Do this before the first `send`, because GitHub makes a
   missing environment without any protection.
5. Create an API token on CurseForge's author site and save it as the `CURSEFORGE_TOKEN` secret of that
   environment. Don't make it a repository or organization secret, and don't paste it anywhere else.
6. Open a pull request that sets `curseforge_publishing=enabled` and both project values, and review the ID
   against the project's page.

GitHub can start **CurseForge publish** by hand only when its file is on the repository's default branch, which
isn't `main` here today. Make `main` the default branch before the first run.

To send a release after that: run **CurseForge publish** on `main` with the version and `send` off, read the
summary, run it again with `send` on, and approve it. After CurseForge approves the file, compare its sha256
and release it there.

To stop: set `curseforge_publishing=disabled`, or delete the token on CurseForge.

[api]: https://support.curseforge.com/support/solutions/articles/9000197321-curseforge-api
