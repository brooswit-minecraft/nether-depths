# QA build

The released mod has no commands of its own. The `/netherdepths` check commands that these docs use are
only in the QA build, `build/fixtures/netherdepths-qa-<version>.jar`. `./gradlew build` makes it next to
the normal jar, and every CI run offers it as the `qa-build` artifact. No release step uploads it.

It is the same mod plus the command classes in `src/qaFixture`, so use it **instead of** the normal jar,
never beside it. All commands need permission level 2. They only read, except
`/netherdepths portalframe place <unlit|lit>`, which writes blocks and is meant for disposable test worlds.

CI starts a real server with each jar: the commands are unknown with the normal one and answer with this one.
`/locate structure netherdepths:...` is vanilla's own command and works with both.
