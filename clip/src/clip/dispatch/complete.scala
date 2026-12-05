package clip.dispatch

import clip.completion.Candidate
import clip.completion.Completer
import clip.completion.Completions
import scala.collection.mutable.ListBuffer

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
  val chain = ListBuffer.empty[Command[?, ?]]
  var current: Command[Any, ?] = command.asInstanceOf[Command[Any, ?]]
  var ctx: Any = ()
  var remaining = words

  while true do
    chain += current
    val result =
      clip.getopt.parse(current.params.map(_.paramDecl), remaining.iterator)

    result.remainder match
      case None =>
        return completeLast(current, ctx, result, remaining, partial)
      case Some((next, rest)) =>
        // an unknown argument, or an option this group doesn't know about
        if current.terminal || next.startsWith("-") && next != "-" then
          return Completions()

        current.getChild(next) match
          case None => return Completions()
          case Some(child) =>
            current.invoke(chain.toSeq, ctx, result.grouped) match
              case InvocationResult.Success(value) => ctx = value
              case _                               => return Completions()
            current = child.asInstanceOf[Command[Any, ?]]
            remaining = rest.toSeq
  end while
  sys.error("unreachable")
end complete

/** Complete the last word, given the parsed words of the command it belongs
  * to.
  */
private def completeLast(
    cmd: Command[?, ?],
    ctx: Any,
    result: clip.getopt.ParseResult,
    words: Seq[String],
    partial: String
): Completions =
  val (named, positional) = cmd.params.partition(_.names.head.startsWith("-"))
  def param(name: String) = cmd.params.find(_.names.head == name)

  // whether everything that follows is positional
  val onlyPositionals = words.contains("--") ||
    result.parsed.exists((name, _) => param(name).exists(_.endOfNamed))

  // the last word is an option which expects a value, e.g. `--opt <tab>`
  val pending =
    for
      last <- words.lastOption
      (name, arg) <- result.parsed.lastOption
      p <- param(name)
      if !p.isFlag && arg.value.isEmpty && arg.param == last
    yield p

  pending match
    case Some(p) => completeValue(p, ctx, partial)
    case None if !onlyPositionals && partial.startsWith("-") =>
      val eq = partial.indexOf('=')
      if eq >= 0 then
        // `--opt=value`
        val name = partial.take(eq)
        named.find(_.names.contains(name)) match
          case Some(p) if !p.isFlag =>
            completeValue(p, ctx, partial.drop(eq + 1))
              .copy(prefix = partial.take(eq + 1))
          case _ => Completions()
      else
        Completions(
          for
            p <- named
            name <- p.names
            if name.startsWith(partial)
          yield Candidate(
            name,
            name + p.argName.map(a => s" <$a>").getOrElse(""),
            p.help
          )
        )
    case None =>
      // find the positional parameter which the word is for, in the same way
      // as the parser assigns positional arguments
      var pos = 0
      for (name, _) <- result.parsed do
        if pos < positional.length && positional(pos).names.head == name then
          if !positional(pos).repeats then pos += 1

      if pos < positional.length then completeValue(positional(pos), ctx, partial)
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
