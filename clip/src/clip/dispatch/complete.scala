package clip.dispatch

import clip.completion.Candidate
import clip.completion.Completer
import clip.completion.Completions

/** Complete the last word of a command line.
  *
  * The words are parsed in the same way as when invoking the command, going
  * down into subcommands. Groups along the way are invoked, so that dynamic
  * completers get the same context as when the command is run. The final
  * command and eager parameters are never invoked.
  *
  * @param words
  *   The complete words of the command line, excluding the program name
  * @param partial
  *   The word being completed, possibly empty
  */
def complete(
    command: Command[Unit, ?],
    words: Seq[String],
    partial: String
): Completions =
  val parsed = parseChain(command, words)
  val last = parsed.levels.length - 1

  parsed.error match
    // a missing subcommand is what is being completed
    case Some((`last`, InvocationResult.MissingCommand())) =>
    case Some(_) => return Completions()
    case None    =>

  // the context passed to the command at each level
  val contexts = collection.mutable.ArrayBuffer[Any](())
  var i = 0
  while i < last do
    val cmd = parsed.levels(i).command.asInstanceOf[Command[Any, ?]]
    val chain = parsed.levels.take(i + 1).map(_.command)
    cmd.invoke(chain, contexts(i), parsed.args(i)) match
      case InvocationResult.Success(value) => contexts += value
      case _                               => return Completions()
    i += 1

  completeLast(parsed.levels(last), contexts.toSeq, partial)
end complete

/** Complete the last word, given the parsed words of the command it belongs
  * to.
  *
  * @param contexts
  *   the context passed to the command at each level of the chain
  */
private def completeLast(
    level: ParsedLevel,
    contexts: Seq[Any],
    partial: String
): Completions =
  val cmd = level.command
  val words = level.input
  val result = level.result
  val named = level.scope.filter(_.param.names.head.startsWith("-"))
  val positional = cmd.params.filterNot(_.names.head.startsWith("-"))
  def scoped(name: String) = level.scope.find(_.param.names.head == name)

  // complete a value of a parameter, with the context of the command which
  // declares it
  def value(s: Scoped, partial: String) =
    completeValue(s.param, contexts(s.level), partial)

  // whether everything that follows is positional
  val onlyPositionals = words.contains("--") ||
    result.parsed.exists((name, _) => scoped(name).exists(_.param.endOfNamed))

  // the last word is an option which expects a value, e.g. `--opt <tab>`
  val pending =
    for
      last <- words.lastOption
      (name, arg) <- result.parsed.lastOption
      s <- scoped(name)
      if s.param.valueRequired && arg.value.isEmpty && arg.param == last
    yield s

  pending match
    case Some(s) => value(s, partial)
    case None if !onlyPositionals && partial.startsWith("-") =>
      val eq = partial.indexOf('=')
      if eq >= 0 then
        // `--opt=value`
        val name = partial.take(eq)
        named.find(_.param.names.contains(name)) match
          case Some(s) if !s.param.isFlag =>
            value(s, partial.drop(eq + 1)).copy(prefix = partial.take(eq + 1))
          case _ => Completions()
      else
        Completions(
          for
            s <- named
            name <- s.param.names
            if name.startsWith(partial)
          yield Candidate(name, name + s.param.value.suffix, s.param.help)
        )
    case None =>
      // find the positional parameter which the word is for, in the same way
      // as the parser assigns positional arguments
      var pos = 0
      for (name, _) <- result.parsed do
        if pos < positional.length && positional(pos).names.head == name then
          if !positional(pos).repeats then pos += 1

      if pos < positional.length then
        completeValue(positional(pos), contexts.last, partial)
      else if !cmd.terminal then
        Completions(
          for
            child <- cmd.listChildren()
            if child.name.startsWith(partial)
          yield Candidate(child.name, child.name, child.help)
        )
      else Completions()
  end match
end completeLast

private def completeValue(p: Param, ctx: Any, partial: String): Completions =
  if p.isFlag then Completions()
  else
    p.completer match
      case Completer.Empty   => Completions()
      case Completer.Default => Completions(files = true)
      case Completer.OneOf(alternatives) =>
        Completions(
          alternatives.filter(_.startsWith(partial)).map(Candidate(_)).toSeq
        )
      case Completer.Dynamic(f) =>
        val candidates =
          f.asInstanceOf[(Any, String) => Iterable[String]](ctx, partial)
        Completions(candidates.map(Candidate(_)).toSeq)

/** Print completions for the command line given by the shell, if the
  * application was started by a completion script.
  *
  * @return
  *   the exit code, if completion was requested
  */
private[clip] def completeIfRequested(
    command: Command[Unit, ?],
    stderr: java.io.PrintStream
): Option[Int] =
  sys.env.get(clip.completion.envVar(command.name)).map:
    case "bash" =>
      val line = sys.env.getOrElse("COMP_LINE", "")
      val point = sys.env
        .get("COMP_POINT")
        .flatMap(_.toIntOption)
        .getOrElse(line.length)
      val columns = sys.env.get("COLUMNS").flatMap(_.toIntOption).getOrElse(80)

      val (words, partial) = clip.completion.splitLine(line.take(point))
      val out = System.out
      val completions = silenced:
        try complete(command, words.drop(1), partial)
        catch case scala.util.control.NonFatal(_) => Completions()

      for line <- clip.completion.BashCompletion.format(
          completions,
          partial,
          columns
        )
      do out.println(line)
      out.flush()
      0
    case other =>
      stderr.println(s"unsupported shell for completion: $other")
      2

/** Run a function with standard output and error discarded, so that any
  * output from groups and completers does not end up in the completions.
  */
private def silenced[A](f: => A): A =
  val out = System.out
  val err = System.err
  val discard = java.io.PrintStream(new java.io.OutputStream:
    def write(b: Int): Unit = ()
  )
  System.setOut(discard)
  System.setErr(discard)
  try Console.withOut(discard)(Console.withErr(discard)(f))
  finally
    System.setOut(out)
    System.setErr(err)
