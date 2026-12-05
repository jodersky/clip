# clip

Composable, declarative command-line parsing for Scala.

Clip is a Scala library for creating command line interfaces, with minimal
boilerplate. It is highly configurable, comes with sensible defaults out of
the box, and has batteries included.

It aims to make the process of writing command line tools quick and fun.

[include:intro]

Clip is available for Scala on the JVM and Scala Native.

You can include it directly from maven central:

```scala
mvn"io.crashbox::clip::0.1.1"
```

It relies on `os-lib`. JDK 25 or greater is required. Certain features only work
on Linux and macOS, x86_64 and arm64.

## Feature tour

- [Annotation-based commands](#annotation-based-commands)
- [Parameter annotations](#parameter-annotations)
  - [Repeated parameters](#repeated-parameters)
  - [Optional values](#optional-values)
  - [Parameter types](#parameter-types)
  - [Eager parameters](#eager-parameters)
- [Subcommands `app server`, `app fetch`, etc](#subcommands-app-server-app-fetch-etc)
  - [Sharing parameters and values](#sharing-parameters-and-values)
  - [Global options](#global-options)
  - [Nested subcommands](#nested-subcommands)
- [Exception handling and error codes](#exception-handling-and-error-codes)
- [Automatically generated bash completion, with dynamic completions](#automatically-generated-bash-completion-with-dynamic-completions)
- [Utilities](#utilities)
  - [Output formatting](#output-formatting)
  - [ANSI color support](#ansi-color-support)
  - [Reading input](#reading-input)
  - [Launching applications](#launching-applications)
  - [Progress bars](#progress-bars)
  - [User directories](#user-directories)
- [Custom config traits](#custom-config-traits)

> [!NOTE]
> the examples shown here assume that the example code can be run as
> `./app`. If you'd like to play along, you have two options:
> 1. clone the repo, and run `./mill examples.<name of example>` instead of `./app`
> 2. use scala-cli, `./scala <example file> --` instead of `./app`

### Annotation-based commands

[include:minimal]

### Parameter annotations

[include:argannots]

#### Repeated parameters

[include:argrepeated]

#### Optional values

[include:argoptional]

#### Parameter types

[include:argtypes]

[include:argtypes2]

#### Eager parameters

[include:argeager]

### Subcommands `app server`, `app fetch`, etc

[include:commands]

#### Sharing parameters and values

[include:commandvalues]

#### Global options

[include:commandglobal]

#### Nested subcommands

[include:commandnested]

### Exception handling and error codes

[include:exceptions]

### Automatically generated bash completion, with dynamic completions

[include:completion1]

[include:completion2]

### Utilities

In addition to command line *parsing*, clip has many features built-in which
help you build *complete* terminal apps.

#### Output formatting

[include:utils-output]

#### ANSI color support

[include:utils-ansi]

#### Reading input

[include:utils-input]

#### Launching applications

[include:utils-launch]

#### Progress bars

[include:utils-progress]

[include:utils-multistatus]

[include:utils-multistatus-scroll]

#### User directories

[include:utils-userdirs]

### Custom config traits

[include:apitraits]

## Internals

Clip is architected around 3 layers:

1. A core command-line parsing system, which iterates over an array of strings
   and associates values to parameters. This is implemented in the `clip.getopt`
   package. This package is fully self-contained, and could be extracted if you
   want to build a different higher-level API, all the while still using the
   same command line syntax.

2. A core command modeling layer. This uses a bunch of case classes to model a
   hierarchy of commands. Each command is essentially a node that has:

     - a definition of parameters
     - a function to call which use said parameters
     - zero or more children

   This layer also implements an `invoke` function which, starting from a root
   command, parses arguments (using the lower layer), and selects child commands
   until calling a final command's function. This layer is contained in the
   `clip.dispatch` package.

3. A meta-programming layer, which defines config traits, annotations and macros
   to construct layer 2 commands based on Scala syntax, and looks up readers.
   This layer is contained in the `clip.derivation` package.

Any frequently used values and types are exported into the root `clip` package.

## Acknowledgments

Clip is inspired by a similarly-named Python project,
[Click](https://click.palletsprojects.com/en/stable/). It borrows many of its
concepts, particularly the CLI utilities.

The shell-completion helpers for formatting completions and debugging are copied
from kubectl and docker.

## See also

Clip is by no means the only library you can use to build command line
interfaces in Scala.

Here are a few other options to check out:

- [scopt](https://github.com/scopt/scopt) A flexible command-line argument
  parser.
- [mainargs](https://github.com/com-lihaoyi/mainargs) Also a declarative
  approach to building CLIs, based on annotations. Handles subcommand grouping
  differently than clip, and I don't think it is designed for nestable
  subcommands which can share data.
- [scala-argparse](github.com/jodersky/scala-argparse) Library for building
  command-line parsers, from the same author of this project. It can be thought
  of as the predecessor to this project, and shares the command-line parser
  code. If you've used it, you'll notice the command-line syntax looks very
  similar.

## Changes

- 0.4.0 2026-12-05

  - Optional values for named parameters: a parameter of type `Boolean | T`
    can be given as `--jobs` (`true`) or `--jobs=4`
  - Global parameters: a named parameter marked with
    `@clip.arg(global = true)` is also accepted after the subcommands of the
    command which declares it, e.g. `app fetch url --verbose`
  - Parameters and commands can be grouped into custom sections in help
    messages, with the `section` option of `@clip.arg`, `@clip.command` and
    `@clip.group`
  - Shell completion is computed by the application itself, using the same
    parser as when running commands.
  - Upgrade to Scala 3.9.0 and Scala Native 0.5.13
  - Require JDK 25 or greater (previously 21)

- 0.3.0 2026-11-11

  - Help and error messages are colored when output is a terminal (respects
    `--color`, `NO_COLOR` and `FORCE_COLOR`)
  - `--color` is now processed before other eager parameters, so that e.g.
    `--color=never --help` works
  - Shell completion no longer depends on the bash-completion package, and
    shows parameter types in completions
  - Implement `launch` and user directories for macOS and Windows
  - Behavior change: `sys.exit()` is only called when a command fails (non-zero
    exit code). On success, the JVM exits normally, i.e. it waits for any
    non-daemon threads to terminate.
  - fix: `style(bold = true)` was not rendered as bold

- 0.2.3 2026-08-29

  Add scroll-region based progress bars, which support arbitrary writes to
  output while still displaying progress bars.

- 0.2.2 2026-07-20

  - Upgrade Mill and Scala versions
  - Add multi-line status indicator

- 0.2.1 2026-04-11

  Add reachability metadata for native images

- 0.2.0 2026-04-07

  - add `clip.log()`, `clip.Input`, and `clip.Output`
  - flip parameters of `clip.abort()`, they are now defined as `clip.abort(message, code)`
  - fix: don't emit empty newline when reading password

- 0.1.1 2026-03-26

  Bump Scala version to avoid `sun.misc.Unsafe` deprecation warnings in newer JDKs.

- 0.1.0 2025-11-19

  Initial release
