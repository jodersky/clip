package clip.dispatch

import scala.collection.mutable
import scala.collection.mutable.ListBuffer

/** A parameter which is accepted at some level of a command chain.
  *
  * @param level
  *   The index in the chain of the command which declares the parameter
  */
private[clip] case class Scoped(param: Param, level: Int)

/** The parameters accepted by a command at the given level of a chain: its own
  * parameters, and the global parameters of the commands above it.
  *
  * A parameter shadows any inherited parameter which has a name in common with
  * it, at its own level and all levels below.
  */
private def scopeOf(
    command: Command[?, ?],
    level: Int,
    inherited: Seq[Scoped]
): Seq[Scoped] =
  val ownNames = command.params.flatMap(_.names).toSet
  command.params.map(Scoped(_, level)) ++
    inherited.filterNot(_.param.names.exists(ownNames))

/** The parameters which the subcommands of a command inherit, given the scope
  * of the command.
  */
private def inheritable(scope: Seq[Scoped]): Seq[Scoped] =
  scope.filter(s => s.param.global && s.param.names.head.startsWith("-"))

/** The scope of every command in a chain */
private[clip] def scopes(chain: Seq[Command[?, ?]]): Seq[Seq[Scoped]] =
  var inherited = Seq.empty[Scoped]
  for (cmd, level) <- chain.zipWithIndex yield
    val scope = scopeOf(cmd, level, inherited)
    inherited = inheritable(scope)
    scope

/** A level of a parsed command line.
  *
  * @param scope
  *   the parameters accepted at this level
  * @param input
  *   the arguments which were parsed at this level (and possibly the ones
  *   following them)
  * @param result
  *   the result of parsing at this level
  */
private[clip] case class ParsedLevel(
    command: Command[?, ?],
    scope: Seq[Scoped],
    input: Seq[String],
    result: clip.getopt.ParseResult
)

/** A command line parsed down the command trie, before any command is invoked.
  *
  * @param args
  *   for each level, the arguments of the command's parameters. Global
  *   parameters get the arguments given at all levels at which they are
  *   accepted.
  * @param error
  *   the error which stopped parsing, and the level at which it occurred
  */
private[clip] case class ParsedChain(
    levels: Seq[ParsedLevel],
    args: Seq[collection.Map[String, Iterable[clip.getopt.Arg]]],
    error: Option[(Int, InvocationResult[Nothing])]
)

/** Parse a command line, going down into subcommands.
  *
  * Commands are not invoked: finding a subcommand doesn't depend on the result
  * of its parent. This way, the arguments of global parameters are known
  * before any command is invoked, wherever they appear on the command line.
  */
private[clip] def parseChain(
    command: Command[?, ?],
    args: Seq[String]
): ParsedChain =
  val levels = ListBuffer.empty[ParsedLevel]
  val argMaps = ListBuffer.empty[mutable.Map[String, ListBuffer[clip.getopt.Arg]]]

  var current = command
  var inherited = Seq.empty[Scoped]
  var input = args
  var error: Option[(Int, InvocationResult[Nothing])] = None
  var done = false

  while !done do
    val level = levels.length
    val scope = scopeOf(current, level, inherited)
    argMaps += mutable.Map.from(
      current.params.map(_.names.head -> ListBuffer.empty[clip.getopt.Arg])
    )

    val result =
      clip.getopt.parse(scope.map(_.param.paramDecl), input.iterator)
    levels += ParsedLevel(current, scope, input, result)

    // credit arguments to the command which declares the parameter
    val byName = scope.map(s => s.param.names.head -> s).toMap
    for (name, arg) <- result.parsed do argMaps(byName(name).level)(name) += arg

    def fail(err: InvocationResult[Nothing]) =
      error = Some(level -> err)
      done = true

    result.remainder match
      case None =>
        if !current.terminal then fail(InvocationResult.MissingCommand())
        done = true
      case Some((next, _)) if current.terminal =>
        fail(InvocationResult.ParamError(unknown = Seq(next)))
      case Some((next, _)) if next.startsWith("-") && next != "-" =>
        // an option which this group doesn't know about, rather than a
        // subcommand name
        fail(InvocationResult.ParamError(unknown = Seq(next)))
      case Some((next, rest)) =>
        current.getChild(next) match
          case None => fail(InvocationResult.UnknownCommand(next))
          case Some(child) =>
            inherited = inheritable(scope)
            current = child
            input = rest.toSeq
  end while

  ParsedChain(levels.toSeq, argMaps.toSeq, error)
end parseChain
