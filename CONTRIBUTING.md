# Contributing to Apache Pekko Persistence JDBC

## General Workflow

This is the process for committing code into main.

1. For non-trivial changes, you will be asked to sign the [CLA](https://www.apache.org/licenses/contributor-agreements.html) if you have not done so before.
2. Before starting to work on a feature or a fix, make sure that there is a ticket for your work in the [issue tracker](https://github.com/apache/pekko-persistence-jdbc/issues). If not, create it first.
3. Perform your work according to the [pull request requirements](#pull-request-requirements).
4. When the feature or fix is completed you should open a [Pull Request](https://help.github.com/articles/using-pull-requests) on [GitHub](https://github.com/apache/pekko-persistence-jdbc/pulls).
5. The Pull Request should be reviewed by other maintainers (as many as feasible/practical). Outside contributors are encouraged to participate in the review process, it is not a closed process.
6. After the review you should fix the issues (review comments, CI failures) by pushing a new commit for new review, iterating until the reviewers give their thumbs up and CI tests pass.
7. If the branch merge conflicts with its target, rebase your branch onto the target branch.

## Pull Request Requirements

For a Pull Request to be considered at all it has to meet these requirements:

1. Pull Request branch should be given a unique descriptive name that explains its intent.
2. Code in the branch should live up to the current code standard:
   - Not violate [DRY](https://en.wikipedia.org/wiki/Don%27t_repeat_yourself).
   - [Boy Scout Rule](https://www.oreilly.com/library/view/97-things-every/9780596809515/ch08.html) needs to have been applied.
3. Regardless if the code introduces new features or fixes bugs or regressions, it must have comprehensive tests.
4. The code must be well documented (see the [Documentation](#documentation) section below).
5. The commit messages must properly describe the changes, see [further below](#creating-commits-and-writing-commit-messages).
6. Do not use ``@author`` tags since it does not encourage [Collective Code Ownership](http://www.extremeprogramming.org/rules/collective.html). Contributors get the credit they deserve in the release notes.

If these requirements are not met then the code should **not** be merged into main, or even reviewed - regardless of how good or important it is. No exceptions.

## Documentation

Documentation should be written in two forms:

1. API documentation in the form of scaladoc/javadoc comments on the Scala and Java user API.
2. Guide documentation in [docs](docs/) subproject using [Paradox](https://github.com/lightbend/paradox) documentation tool. This documentation should give a short introduction of how a given connector should be used.

## External Dependencies

All the external runtime dependencies for the project, including transitive dependencies, must have an open source license that is equal to, or compatible with, [Apache 2](https://www.apache.org/licenses/LICENSE-2.0).

This must be ensured by manually verifying the license for all the dependencies for the project:

1. Whenever a committer to the project changes a version of a dependency (including Scala) in the build file.
2. Whenever a committer to the project adds a new dependency.
3. Whenever a new release is cut (public or private for a customer).

Every external dependency listed in the build file must have a trailing comment with the license name of the dependency.

Which licenses are compatible with Apache 2 are defined in [this doc](https://www.apache.org/legal/3party.html#category-a), where you can see that the licenses that are listed under ``Category A`` automatically compatible with Apache 2, while the ones listed under ``Category B`` needs additional action:

> Each license in this category requires some degree of [reciprocity](https://www.apache.org/legal/3party.html#define-reciprocal); therefore, additional action must be taken in order to minimize the chance that a user of an Apache product will create a derivative work of a reciprocally-licensed portion of an Apache product without being aware of the applicable requirements.

### Ignoring formatting commits in git blame

Throughout the history of the codebase various formatting commits have been applied as the scalafmt style has evolved over time, if desired
one can setup git blame to ignore these commits. The hashes for these specific are stored in [this file](.git-blame-ignore-revs) so to configure
git blame to ignore these commits you can execute the following.

```shell
git config blame.ignoreRevsFile .git-blame-ignore-revs
```

## Pull request titles

A type prefix is optional. Both `Document database setup` and
`doc: document database setup` are descriptive pull request titles.
Individual commits do not need a type prefix. When squash-merging, maintainers can edit
the final commit subject to describe the change.

For release-note pull requests, keep `Release notes for <version>` in the title,
with that capitalization, so the release workflow can find it.

## Reviewing changes

**Check new-file license headers before pushing or merging.** List added files separately against the
target mainline (for example, `git diff --name-only --find-renames --diff-filter=A upstream/main...HEAD`).
For stacked pull requests, also compare against the direct parent branch to identify the files added
by this layer. Check the origin and header of each added file. New source and test files written
independently must use the repository's standard ASF Apache-2.0 header without Akka attribution.
Using an existing API or independently implementing equivalent behavior does not make a file
Akka-derived. If you copy or adapt upstream code, check its license and preserve the required notices.
Passing formatting, tests, or CI does not replace this check.

**Keep a stack of focused commits during development and review.** Each commit should explain one
coherent change. Append focused commits for review feedback so reviewers can see what changed
since the previous round. Do not squash or force-push simply to tidy a branch under review.
If the pull request is squash-merged, squash at merge time. For separately reviewable changes
that depend on each other, use stacked pull requests and identify the order in the descriptions.

## Creating Commits And Writing Commit Messages

Follow these guidelines when creating public commits and writing commit messages.

1. First line should be a descriptive sentence what the commit is doing, including the ticket number. It should be possible to fully understand what the commit does—but not necessarily how it does it—by just reading this single line. We follow the “imperative present tense” style for commit messages ([more info here](https://tbaggery.com/2008/04/19/a-note-about-git-commit-messages.html)).

   It is **not ok** to only list the ticket number, type "minor fix" or similar.
   If the commit is a small fix, then you are done. If not, go to 2.

2. Following the single line description should be a blank line followed by an enumerated list with the details of the commit.

3. Add keywords for your commit (depending on the degree of automation we reach, the list may change over time):
    * ``Review by @gituser`` - if you want to notify someone on the team. The others can, and are encouraged to participate.

Example:

    Add eventsByTag query #123

    * Details 1
    * Details 2
    * Details 3

## How To Enforce These Guidelines?

1. [Github Actions CI builds](https://github.com/apache/pekko-persistence-jdbc/actions) builds artifacts, runs the tests and sets Pull Request status accordingly of results in GitHub.
2. [Scalafmt](https://scalameta.org/scalafmt/) enforces some of the code style rules.
3. [sbt-header plugin](https://github.com/sbt/sbt-header) manages consistent copyright headers in every source file.

## Formatter configuration

Formatting follows Apache Pekko core: Scalafmt wraps long grouped import
selectors one per line, and Javafmt targets Java 17 without sorting imports.
Keep repository-specific source exclusions when updating these settings. Import organization is handled
separately from this formatter configuration.

Run `sbt scalafmtAll scalafmtSbt javafmtAll` to apply formatting and
`sbt scalafmtCheckAll scalafmtSbtCheck javafmtCheckAll` to verify it.

### Organizing Scala imports

Run `sbt sortImports` using the default Scala 2.13 version to organize imports.
This enables SemanticDB for the sbt session, applies Scalafix `OrganizeImports`
to the root project and its aggregated compile and test sources, then runs Scalafmt. Import organization is
separate from `applyCodeStyle` because it requires compilation.
The `integration` project is not aggregated by the root project. To organize
it explicitly, run:

```sh
sbt 'scalafixEnable' 'integration/scalafixAll OrganizeImports' 'integration/scalafmtAll'
```

The configuration preserves relative imports, groups imports by their resolved
package and removes unused imports using compiler diagnostics. Scalafmt no
longer sorts imports independently.

Run `scripts/check-organize-imports.sh` for a focused regression check of
grouping, relative imports, unused import removal and idempotence. It creates
an isolated temporary build and accepts an alternative sbt launcher as arguments.
Set `SCALA_VERSION` to exercise another supported Scala version.

Imports of members such as `OffsetSyntax._` should use the complete package
path, for example `org.apache.pekko.persistence.jdbc.state.OffsetSyntax._`,
rather than relying on a preceding import of `OffsetSyntax`. Sorting such
dependent relative imports can otherwise put the member import before its owner.
