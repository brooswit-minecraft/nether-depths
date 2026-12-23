# Nexus Mods release checklist

Nexus Mods is done by hand, on its website, by the account's owner. Nothing in this repository uploads
there. Nexus announced an official [upload API in open beta][nexus-api] in March 2026 for updating existing
mods; it isn't used here, and using it would be a separate decision.

Rules last read on December 23, 2026. Read the two linked pages again before the first upload, because new
AI rules apply in full from January 2, 2027.

## Before the first page

- [ ] The release exists on GitHub and is the one to list.
- [ ] It is decided whether the `/netherdepths` check commands, above all `portalframe place`
      stay in the released jar. See `docs/curseforge-publishing.md`.
- [ ] The account's owner has read Nexus's terms and [file submission guidelines][rules].
- [ ] Every claim in the description is true of this version. Nexus prohibits misleading descriptions.

## Get the exact file

- [ ] Download `netherdepths-<version>.jar` from the GitHub release. Don't rebuild it.
- [ ] Check its sha256 against the one GitHub shows beside the file. For 0.4.0 it is
      `fa02b50300f45a306bcae272c0997ab9fbf3ff388e0997608b86cb1d9f8c0d30`.
- [ ] If the upload form takes a `.jar`, upload that file as it is. If it wants an archive, put only the
      untouched jar in a `.zip`. Nexus recommends zip or 7z over rar, and refuses password-protected files.
      Nexus also refuses "additional archives inside the mod structure". If it quarantines the zip because of
      the jar, ask its support; don't repack the jar.

## Fill in the page

- [ ] Game: Minecraft. Name: Nether Depths. Version: the same as on GitHub.
- [ ] Near the top, say "Minecraft 1.21.1, NeoForge 21.1.250 or newer", and to install it on the server and every client.
- [ ] Required mods: none.
- [ ] Near the top, say that Nether portals don't work at or above Y=0 in the Overworld, and that this is
      on as soon as the mod is installed.
- [ ] Say that the Nether floor is off until someone turns it on: either the world type is picked for a new world,
      or `netherFloorOverlayDimensions` is filled in. Advise a backup before turning it on in an existing world.
- [ ] Changelog: the GitHub release notes. License: MIT. Link the GitHub repository as the source.
- [ ] A full GitHub release goes under Main files. For a GitHub prerelease, put "alpha" or "beta" in the
      file's name and description, and don't replace the current main file with it.
- [ ] Permissions: Nexus's new "AI Training/Tool Usage" and "Forks/Parallel Versions" choices start at
      "Ask Me". Choose them on purpose and keep them consistent with the MIT license.
- [ ] Pictures are real screenshots of this version.

## Tag the AI use

Nexus requires disclosure and allows AI-made mods when the tag is right. Its [AI policy][ai] has three tags.

- [ ] **AI-Generated Content: yes.** Nexus uses it where "AI produced the majority of the code", which is
      the case for this mod.
- [ ] **AI Media: yes** if the page text or any picture was made with AI. Nexus counts "AI promotional art,
      thumbnails, videos, mod page descriptions". This repository's README was
      written with AI.
- [ ] **AI Assisted: no.** That tag is for "Developer-led code, content, or mod assets, with limited AI
      involvement" and asks for evidence of it.
- [ ] Say it in the description too, for example: "Most of this mod's code and this page's text were written
      with AI coding tools, directed and tested by the author." Change it if it isn't accurate.

## Publish and check

- [ ] The account's owner reads the whole page, then publishes it.
- [ ] After the virus scan, download the file from the page and compare the jar's sha256 again.
- [ ] Install that download on a clean NeoForge 1.21.1 server and client, and start both.
- [ ] Add the page's link to the README in a pull request.

## Each later release

- [ ] Repeat "Get the exact file" and "Publish and check".
- [ ] Upload the new version, move the previous main file to old files, and add the changelog.
- [ ] Check that the tags and requirements are still right.

[nexus-api]: https://www.nexusmods.com/news/15454
[rules]: https://help.nexusmods.com/article/28-file-submission-guidelines
[ai]: https://help.nexusmods.com/article/180-ai-policy-changes-2026
