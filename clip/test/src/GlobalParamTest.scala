import utest.*

import clip.completion.Completer
import clip.dispatch.ArgValue
import clip.dispatch.Command
import clip.dispatch.InvocationResult
import clip.dispatch.Param

object GlobalParamTest extends TestSuite:

  def values(args: collection.Map[String, Iterable[clip.getopt.Arg]], name: String) =
    args(name).map(_.value.getOrElse("")).mkString("[", ",", "]")

  // app [--verbose (global)] (op [--factor <n> (global)] (multiply <operand> | shadow [--factor <n>]) | mid [--verbose] leaf)
  val multiply = Command[String, String](
    name = "multiply",
    params = Seq(Param(Seq("operand"))),
    invoke = (_, ctx, args) => InvocationResult.Success(s"$ctx op=${values(args, "operand")}")
  )
  val shadow = Command[String, String](
    name = "shadow",
    params = Seq(Param(Seq("--factor"))),
    invoke = (_, ctx, args) => InvocationResult.Success(s"$ctx own=${values(args, "--factor")}")
  )
  val op = Command[String, String](
    name = "op",
    listChildren = () => Seq(multiply, shadow),
    getChild = Map("multiply" -> multiply, "shadow" -> shadow).get,
    params = Seq(
      Param(
        Seq("--factor", "-f"),
        value = ArgValue.Required("n"),
        help = "The factor",
        global = true,
        // completes with the context of op, i.e. the result of app
        completer = Completer.Dynamic[String]((ctx, _) => Seq(ctx))
      )
    ),
    invoke = (_, ctx, args) => InvocationResult.Success(s"$ctx f=${values(args, "--factor")}"),
    terminal = false
  )
  val leaf = Command[String, String](
    name = "leaf",
    invoke = (_, ctx, _) => InvocationResult.Success(ctx)
  )
  val mid = Command[String, String](
    name = "mid",
    listChildren = () => Seq(leaf),
    getChild = Map("leaf" -> leaf).get,
    // not global, but hides app's --verbose for mid and leaf
    params = Seq(Param(Seq("--verbose"), value = ArgValue.Flag)),
    invoke = (_, ctx, args) => InvocationResult.Success(s"$ctx mid-v=${args("--verbose").size}"),
    terminal = false
  )
  val app = Command[Unit, String](
    name = "app",
    listChildren = () => Seq(op, mid),
    getChild = Map("op" -> op, "mid" -> mid).get,
    params = Seq(
      Param(Seq("--verbose"), value = ArgValue.Flag, help = "Talk more", global = true)
    ),
    invoke = (_, _, args) => InvocationResult.Success(s"v=${args("--verbose").size}"),
    terminal = false
  )

  def run(line: String) = clip.dispatch.invokeRaw(app, (), line.split(" ").toSeq)._2
  def ok(s: String) = InvocationResult.Success(s)

  val tests = Tests:
    test("global parameters can be given below the command declaring them"):
      assert(run("op --factor 3 multiply 2") == ok("v=0 f=[3] op=[2]"))
      assert(run("op multiply 2 --factor 3") == ok("v=0 f=[3] op=[2]"))
      assert(run("op multiply --factor=3 2") == ok("v=0 f=[3] op=[2]"))
      assert(run("op multiply -f 3 2") == ok("v=0 f=[3] op=[2]"))
      assert(run("op multiply 2 --verbose") == ok("v=1 f=[] op=[2]"))

    test("but not above"):
      assert(run("--factor 3 op multiply 2") == InvocationResult.ParamError(unknown = Seq("--factor")))

    test("all occurrences go to the declaring command"):
      assert(run("op --factor 2 multiply 1 --factor 3") == ok("v=0 f=[2,3] op=[1]"))

    test("own parameters shadow global ones"):
      assert(run("op --factor 2 shadow --factor 3") == ok("v=0 f=[2] own=[3]"))
      assert(run("op shadow --factor 3") == ok("v=0 f=[] own=[3]"))

    test("shadowing applies to subcommands, even if not global"):
      assert(run("mid --verbose leaf") == ok("v=0 mid-v=1"))
      assert(run("mid leaf --verbose") == InvocationResult.ParamError(unknown = Seq("--verbose")))
      assert(run("--verbose mid leaf") == ok("v=1 mid-v=0"))

    test("help lists inherited global parameters"):
      val buffer = java.io.ByteArrayOutputStream()
      val out = java.io.PrintStream(buffer)
      clip.dispatch.help2(out, Seq(app, op, multiply))
      out.flush()
      val help = buffer.toString()
      assert(help.contains("Global options:"))
      assert(help.contains("--verbose"))
      assert(help.contains("-f, --factor <n>"))

      // shadowed parameters are not listed
      buffer.reset()
      clip.dispatch.help2(out, Seq(app, mid, leaf))
      out.flush()
      assert(!buffer.toString().contains("Global options:"))

    test("completion"):
      def complete(line: String) =
        val (words, partial) = clip.completion.splitLine(line)
        clip.dispatch.complete(app, words.drop(1), partial).candidates.map(_.value)

      assert(complete("app op multiply --") == Seq("--factor", "--verbose"))
      assert(complete("app op shadow --") == Seq("--factor", "--verbose"))
      assert(complete("app mid leaf --") == Seq())
      // dynamic completers get the context of the command declaring the param
      assert(complete("app op multiply --factor ") == Seq("v=0"))
      assert(complete("app op multiply --verbose --factor=") == Seq("v=1"))

    test("derived commands"):
      object Container:
        @clip.group()
        def app(@clip.arg("--verbose", global = true) verbose: Boolean = false) =
          verbose

        @clip.command()
        def run(@clip.context verbose: Boolean, name: String) = (verbose, name)

        val cmd = clip.derivation.commandFor(this)

      def run(args: String*) =
        clip.dispatch.invokeRaw(Container.cmd, (), args)._2

      assert(run("run", "a") == InvocationResult.Success((false, "a")))
      assert(run("run", "a", "--verbose") == InvocationResult.Success((true, "a")))
      // given twice to a parameter which isn't repeated
      assert(
        run("--verbose", "run", "a", "--verbose") ==
          InvocationResult.ParamError(invalid = Seq(("--verbose", "too many arguments")))
      )
