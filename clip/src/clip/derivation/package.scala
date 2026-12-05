package clip.derivation

import clip.dispatch.Command
import clip.dispatch.InvocationResult
import clip.dispatch.InvokeEager
import scala.annotation.StaticAnnotation
import clip.derivation.ReadResult

/** Annotate a function with `@command()` to make it callable from the command
  * line.
  * @param name
  *   The name of the command. If not provided, the method name is used.
  * @param help
  *   A short description of the command, used in help messages
  * @param version
  *   An optional version string for the command
  * @param eagers
  *   An optional list of eager parameters to add to this command
  * @param section
  *   The section under which this command is listed in its parent's help
  *   message. Commands without a section are listed under "Commands".
  */
class command(
    name: String = null,
    help: String = "",
    version: String = null,
    eagers: Seq[clip.dispatch.EagerParam] = Seq(),
    section: String = ""
) extends StaticAnnotation

/** A group can be used to pass a context into other commands
  *
  * @param name
  *   The name of the group. If not provided, the method name is used.
  * @param help
  *   A short description of the group, used in help messages
  * @param version
  *   An optional version string for the group
  * @param eagers
  *   An optional list of eager parameters to add to this group
  * @param subcommands
  *   An optional list of subcommands to add to this group
  * @param section
  *   The section under which this group is listed in its parent's help
  *   message. Commands without a section are listed under "Commands".
  */
class group(
    name: String = null,
    help: String = "",
    version: String = null,
    eagers: Seq[clip.dispatch.EagerParam] = Seq(),
    subcommands: Seq[Command[?, ?]] = Seq(),
    section: String = ""
) extends StaticAnnotation

/** Annotate a parameter with `@context()` to indicate that its value should be
  * provided from the command's parent group.
  */
class context() extends StaticAnnotation

/** Create commands for all methods annotated with `@command`/`@group` in the
  * given container object.
  *
  * Note that this will return a collection of all commands, not a single
  * command that you can run. Use `commandFor` or `main` to get a top-level
  * command. This is mainly useful for adding child commands to a parent
  * manually in complex CLI applications.
  *
  * @see
  *   clip.derivation.commandFor
  *
  * @param container
  *   An object containing methods annotated with `@command`/`@group`
  * @return
  *   A list of commands derived from the container object
  */
inline transparent def subcommandsFor(
    container: AnyRef
): List[Command[?, ?]] =
  ${ subcommandsForImpl('container) }

// all our macros are contained in the `macros` helper class, but we can't
// instantiate that directly from inline methods, so we use a "telescopic"
// function instead, which simply forwards to the actual macro implementation
private def subcommandsForImpl(using
    qctx: scala.quoted.Quotes
)(container: scala.quoted.Expr[AnyRef]) =
  macros().childCommands(container)

/** Create a command for a container object. The container object must have
  * either:
  *
  *   1. a single method annotated with `@command`/`@group`, or
  *   2. a single method annotated with `@group` and multiple methods annotated
  *      with `@command`
  *
  * In case of a single `@command`/`@group`, that method is used to generate the
  * command. In case of a `@group` with multiple `@command`s, the group is used
  * as the top-level command, and the commands are added as children
  * automatically (in addition to any explicitly added subcommands).
  */
inline transparent def commandFor(
    container: AnyRef
): Command[?, ?] =
  ${ commandForImpl('container, 'false) }

inline transparent def commandFor(
    container: AnyRef,
    inline root: Boolean
): Command[?, ?] =
  ${ commandForImpl('container, 'root) }

// all our macros are contained in the `macros` helper class, but we can't
// instantiate that directly from inline methods, so we use a "telescopic"
// function instead, which simply forwards to the actual macro implementation
private def commandForImpl(using
    qctx: scala.quoted.Quotes
)(container: scala.quoted.Expr[AnyRef], root: scala.quoted.Expr[Boolean]) =
  macros().commandOrGroup(container, root.valueOrAbort)

/** Create a top-level command from a container object and invoke it with the
  * given arguments.
  *
  * This is similar to calling `commandFor` and then invoking the resulting
  * command. It is intended to be used as an application's `main` method.
  *
  * ```
  * def main(args: Array[String]): Unit = clip.main(this, args)
  * ```
  */
inline def main(container: AnyRef, args: Array[String]): Unit = ${
  mainImpl('container, 'args)
}

private def mainImpl(using
    qctx: scala.quoted.Quotes
)(
    containerExpr: scala.quoted.Expr[AnyRef],
    argsExpr: scala.quoted.Expr[Array[String]]
) =
  import qctx.reflect.*

  macros().commandOrGroup(containerExpr, true) match
    case '{ $cmd: Command[Unit, ?] } =>
      '{
        val code = clip.dispatch.invoke($cmd, $argsExpr.toSeq)
        if code != 0 then
          sys.exit(code)
      }
    case _ =>
      report.errorAndAbort(
        s"container must be a command or group that takes Unit context"
      )

/** A config trait is used to contain "globally configurable" aspects of the
  * command derivation system. It is only intended to be extended by advanced
  * users who want to customize the behavior of the derivation system.
  *
  * For example, it is used to make readers path-dependent on `arg` annotations,
  * which in turn can then be extended by users to define their own readers for
  * given parameter types globally.
  */
trait Api extends ReaderApi with clip.completion.CompletionApi:

  given readerFromString[A](using fs: clip.readers.FromString[A]): Reader[A]
  with
    def read(str: String): ReadResult[A] =
      fs.fromString(str) match
        case Left(msg)    => ReadResult.Error(msg)
        case Right(value) => ReadResult.Success(value)
    def typeName: String = fs.typeName

  given outputReader(using pr: Reader[os.Path]): Reader[clip.util.Output] with
    def read(str: String): ReadResult[clip.util.Output] =
      str match
        case "-" =>
          ReadResult.Success(clip.util.Output.Stdout)
        case path =>
          pr.read(path) match
            case ReadResult.Error(err) =>
              ReadResult.Error(err)
            case ReadResult.Success(path) =>
              ReadResult.Success(clip.util.Output.File(path))

    def typeName: String = "file path or - for stdout"

  given inputReader(using pr: Reader[os.Path]): Reader[clip.util.Input] with
    def read(str: String): ReadResult[clip.util.Input] =
      str match
        case "-" =>
          ReadResult.Success(clip.util.Input.Stdin)
        case path =>
          pr.read(path) match
            case ReadResult.Error(err) =>
              ReadResult.Error(err)
            case ReadResult.Success(path) =>
              ReadResult.Success(clip.util.Input.File(path))

    def typeName: String = "file path or - for stdin"

  /** Annotate a parameter with @arg to indicate that its value should be
    * provided by a command-line argument.
    *
    * @param name
    *   The name of the argument (e.g., "--foo" or "-f", "foo", etc.). Note that
    *   the name influences how the argument is parsed from the command line:
    *   - if the name starts with "--" or "-", it is treated as a named argument
    *     (that can occur in any order)
    *   - otherwise, it is treated as a positional argument (the order matters)
    * @param aliases
    *   Alternative names for the argument (e.g., "-f" for "--foo")
    * @param description
    *   A short description of the argument, used in help messages
    * @param repeats
    *   Whether the argument can be repeated multiple times to collect multiple
    *   values (e.g., `--tag foo --tag bar`)
    * @param reader
    *   An optional custom reader for this argument. If not provided, a default
    *   reader will be used.
    * @param completer
    *   An optional custom completion function for this argument. If not
    *   provided, a default completion function based on the argument type will
    *   be used.
    * @param section
    *   The section under which this argument is listed in help messages.
    *   Arguments without a section are listed under "Options" or "Positional
    *   arguments".
    * @param global
    *   Whether this (named) argument is also accepted after the command's
    *   subcommands, e.g. `app sub --verbose` for an argument `--verbose` of
    *   `app`. Its value is still passed to the command which declares it.
    */
  case class arg(
      name: String,
      aliases: Seq[String] = Seq(),
      help: String = "",
      repeats: Boolean = false,
      reader: Reader[?] = null, // override reader
      completer: clip.completion.Completer = null, // override completer
      section: String = "",
      global: Boolean = false
  ) extends StaticAnnotation

  /** Parse a parameter which can be given at most once.
    *
    * @param bare
    *   The value of the parameter if it is given without a value (e.g. `true`
    *   for `--verbose`). If empty, a value is required.
    */
  def parseSingleParam[P](
      name: String,
      args: Iterable[clip.getopt.Arg],
      reader: Reader[P],
      default: Option[() => P],
      bare: Option[P]
  ): InvocationResult[P] =
    if args.isEmpty then
      default match
        case Some(d) => InvocationResult.Success(d())
        case None    => InvocationResult.ParamError(missing = Seq(name))
    else if args.size > 1 then
      InvocationResult.ParamError(invalid = Seq((name, "too many arguments")))
    else
      val arg = args.head
      arg.value match
        case None =>
          bare match
            case Some(value) => InvocationResult.Success(value)
            case None =>
              InvocationResult.ParamError(invalid =
                Seq((arg.param, "argument expected"))
              )
        case Some(value) =>
          reader.read(value) match
            case ReadResult.Error(msg) =>
              InvocationResult.ParamError(invalid = Seq((arg.param, msg)))
            case ReadResult.Success(a) =>
              InvocationResult.Success(a)

  def parseRepeatedParam[Elem, Col](
      flag: Boolean,
      args: Iterable[clip.getopt.Arg],
      reader: Reader[Elem],
      factory: scala.collection.Factory[Elem, Col]
  ): InvocationResult[Col] =
    val builder = factory.newBuilder

    val argsIt = args.iterator
    while argsIt.hasNext do
      val arg = argsIt.next()
      val nameUsed = arg.param
      val valueOpt = arg.value

      val result = valueOpt match
        case Some(value) =>
          reader.read(value)
        case None if flag =>
          reader.read("true")
        case None =>
          return InvocationResult.ParamError(invalid =
            Seq((nameUsed, "argument expected"))
          )

      result match
        case ReadResult.Error(msg) =>
          return InvocationResult.ParamError(invalid = Seq((nameUsed, msg)))
        case ReadResult.Success(v) =>
          builder += v

    InvocationResult.Success(builder.result())

  /** Eager parameters to add to each command
    * @param root
    *   Whether this is the root command
    * @param version
    *   If a version string was provided for the command
    * @return
    *   A sequence of eager parameters to add to the command
    */
  def eagerParams(
      root: Boolean,
      version: Option[String]
  ): Seq[clip.dispatch.EagerParam] =
    val params = collection.mutable.ListBuffer.empty[clip.dispatch.EagerParam]
    // --color comes first, so that it takes effect for the output of other
    // eager params (e.g. `--color=never --help`)
    if root then params += clip.dispatch.StandardEagerParams.color()

    params += clip.dispatch.StandardEagerParams.help()

    if version.isDefined then
      params += clip.dispatch.StandardEagerParams.version(version.get)

    if root then
      params += clip.dispatch.StandardEagerParams.completion()

    params.result()

  // TODO: should this really be in clip.derivation.Api?
  def prompt[A](
      message: String,
      default: A | Null = null,
      password: Boolean = false,
      showDefault: Boolean = true,
      defaultString: A => String = (a: A) => a.toString
  )(using reader: Reader[A]): A =
    if clip.util.term.isatty(0) then
      while true do
        val msg =
          if showDefault && default != null then
            s"$message [default: ${defaultString(default.asInstanceOf[A])}]"
          else message

        val input = if password then
          clip.util.termui.echo(msg + " (input hidden): ", nl = false)
          clip.util.term.readHidden()
        else
          clip.util.termui.echo(msg + ": ", nl = false)
          scala.io.StdIn.readLine()

        if (input == null || input.isEmpty) && default != null then
          return default.asInstanceOf[A]
        else if input == null then clip.util.abort("No input provided", 2)

        reader.read(input) match
          case ReadResult.Error(msg) =>
            clip.util.termui.echo(s"Invalid input: $msg")
          case ReadResult.Success(v) =>
            return v

      sys.error("unreachable")
    else if default != null then
      // not a tty, but we have a default, so just use that
      return default.asInstanceOf[A]
    else
      clip.util.abort(
        "Cannot prompt for input in non-interactive terminal (no default provided)",
        2
      )

  def confirm(
      message: String,
      default: Boolean = false
  ): Boolean =
    if clip.util.term.isatty(0) then
      val defaultStr = if default then "Y/n" else "y/N"
      while true do
        clip.util.termui.echo(s"$message [$defaultStr]: ", nl = false)
        val input = scala.io.StdIn.readLine()

        if input == null || input.isEmpty then return default
        else
          input.toLowerCase() match
            case "y" | "yes" => return true
            case "n" | "no"  => return false
            case _           =>
              clip.util.termui.echo(
                s"Invalid input: please enter 'y' or 'n'",
                err = true
              )

      sys.error("unreachable")
    else
      // not a tty, just use the default
      default

object default extends Api
