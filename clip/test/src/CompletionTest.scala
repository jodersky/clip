import utest.*

import clip.completion.BashCompletion
import clip.completion.Candidate
import clip.completion.Completer
import clip.completion.Completions
import clip.dispatch.Command
import clip.dispatch.InvocationResult
import clip.dispatch.Param

object CompletionTest extends TestSuite:

  // app [--set <int>] (list <name> | show <a> <b>... [--item <item>] [--all] [--out <file>])
  val list = Command[String, Unit](
    name = "list",
    help = "List things",
    params = Seq(
      Param(
        Seq("name"),
        completer = Completer.OneOf(Seq("alpha", "beta", "bravo"))
      )
    ),
    invoke = (_, _, _) => InvocationResult.Success(())
  )

  val show = Command[String, Unit](
    name = "show",
    params = Seq(
      Param(Seq("a"), completer = Completer.OneOf(Seq("first"))),
      Param(
        Seq("b"),
        repeats = true,
        completer = Completer.OneOf(Seq("more"))
      ),
      Param(
        Seq("--item", "-i"),
        value = clip.dispatch.ArgValue.Required("item"),
        help = "An item",
        completer = Completer.Dynamic[String]((ctx, partial) =>
          Seq(s"$ctx-1", s"$ctx-2", "other").filter(_.startsWith(partial))
        )
      ),
      Param(Seq("--all"), value = clip.dispatch.ArgValue.Flag, help = "Everything"),
      Param(Seq("--out"), value = clip.dispatch.ArgValue.Required("file"), completer = Completer.Default),
      Param(
        Seq("--jobs"),
        value = clip.dispatch.ArgValue.Optional("n"),
        completer = Completer.OneOf(Seq("1", "2"))
      )
    ),
    invoke = (_, _, _) => InvocationResult.Success(())
  )

  val app = Command[Unit, String](
    name = "app",
    listChildren = () => Seq(list, show),
    getChild = Map("list" -> list, "show" -> show).get,
    params = Seq(Param(Seq("--set"), value = clip.dispatch.ArgValue.Required("int"))),
    invoke = (_, _, args) =>
      val set = args("--set").headOption.flatMap(_.value).getOrElse("x")
      if set == "fail" then InvocationResult.ParamError(invalid = Seq(("--set", "")))
      else InvocationResult.Success(set)
    ,
    terminal = false
  )

  def values(line: String): Seq[String] =
    val (words, partial) = clip.completion.splitLine(line)
    clip.dispatch.complete(app, words.drop(1), partial).candidates.map(_.value)

  val tests = Tests:
    test("splitLine"):
      import clip.completion.splitLine
      assert(splitLine("") == (Seq(), ""))
      assert(splitLine("app") == (Seq(), "app"))
      assert(splitLine("app ") == (Seq("app"), ""))
      assert(splitLine("app  a   b") == (Seq("app", "a"), "b"))
      assert(splitLine("app 'a b' \"c d\" e\\ f ") == (Seq("app", "a b", "c d", "e f"), ""))
      assert(splitLine("app \"a\\\"b\" 'c") == (Seq("app", "a\"b"), "c"))
      assert(splitLine("app --opt=x") == (Seq("app"), "--opt=x"))

    test("subcommands"):
      assert(values("app ") == Seq("list", "show"))
      assert(values("app s") == Seq("show"))
      assert(values("app nope ") == Seq())

    test("option names"):
      assert(values("app -") == Seq("--set"))
      assert(values("app show --") == Seq("--item", "--all", "--out", "--jobs"))
      assert(values("app show -") == Seq("--item", "-i", "--all", "--out", "--jobs"))
      assert(values("app show --a") == Seq("--all"))
      // options are not offered unless asked for
      assert(values("app show first ") == Seq("more"))
      // nor after `--`
      assert(values("app show -- -") == Seq())
      assert(values("app show -- f") == Seq("first"))

    test("option names have labels and help"):
      val (words, partial) = clip.completion.splitLine("app show --")
      val c = clip.dispatch.complete(app, words.drop(1), partial)
      assert(
        c.candidates.take(2) == Seq(
          Candidate("--item", "--item <item>", "An item"),
          Candidate("--all", "--all", "Everything")
        )
      )

    test("positionals"):
      assert(values("app list ") == Seq("alpha", "beta", "bravo"))
      assert(values("app list b") == Seq("beta", "bravo"))
      assert(values("app list beta ") == Seq())
      // repeated positionals
      assert(values("app show ") == Seq("first"))
      assert(values("app show first ") == Seq("more"))
      assert(values("app show first more more ") == Seq("more"))
      // options in between
      assert(values("app show --all first ") == Seq("more"))
      assert(values("app show --item x first ") == Seq("more"))

    test("option values"):
      assert(values("app show --item ") == Seq("x-1", "x-2", "other"))
      assert(values("app show -i ") == Seq("x-1", "x-2", "other"))
      assert(values("app show --item o") == Seq("other"))
      assert(values("app show --all ") == Seq("first"))

    test("optional values"):
      // the value of --jobs can only be given after '=', so the next word is a
      // positional argument
      assert(values("app show --jobs ") == Seq("first"))
      assert(values("app show --jobs=") == Seq("1", "2"))
      assert(values("app show --jobs first ") == Seq("more"))
      val (words, partial) = clip.completion.splitLine("app show --j")
      assert(
        clip.dispatch.complete(app, words.drop(1), partial).candidates ==
          Seq(Candidate("--jobs", "--jobs[=<n>]"))
      )

    test("option values after ="):
      val (words, partial) = clip.completion.splitLine("app show --item=x")
      val c = clip.dispatch.complete(app, words.drop(1), partial)
      assert(c.prefix == "--item=")
      assert(c.candidates.map(_.value) == Seq("x-1", "x-2"))
      assert(values("app show --all=") == Seq())

    test("dynamic completers get the context"):
      assert(values("app --set a show --item ") == Seq("a-1", "a-2", "other"))
      assert(values("app --set=b show --item=") == Seq("b-1", "b-2", "other"))
      // a failing group means no context, hence no completion
      assert(values("app --set fail show --item ") == Seq())

    test("files"):
      val (words, partial) = clip.completion.splitLine("app show --out ")
      assert(clip.dispatch.complete(app, words.drop(1), partial).files)

    test("bash format"):
      def format(c: Completions, word: String, columns: Int = 80) =
        BashCompletion.format(c, word, columns)

      val values = Completions(Seq(Candidate("bar"), Candidate("baz")))
      assert(format(values, "ba") == Seq("", "bar", "baz"))
      assert(format(Completions(files = true), "") == Seq("files"))
      // a single candidate is inserted without help text
      assert(
        format(Completions(Seq(Candidate("--all", "--all", "help"))), "--a") ==
          Seq("", "--all")
      )
      assert(format(Completions(Seq(Candidate("--opt="))), "--o") == Seq("nospace", "--opt="))

      // bash only replaces the part of the word after '=' or ':'
      assert(
        format(values.copy(prefix = "--opt="), "--opt=b") == Seq("", "bar", "baz")
      )
      assert(
        format(Completions(Seq(Candidate("http://a"), Candidate("http://b"))), "http:/") ==
          Seq("", "//a", "//b")
      )

      // labels are aligned, and help is truncated to fit
      val options = Completions(
        Seq(
          Candidate("--item", "--item <item>", "An item"),
          Candidate("--all", "--all", "Show everything there is"),
          Candidate("--x", "--x", "")
        )
      )
      assert(
        format(options, "--") == Seq(
          "",
          "--item <item>  (An item)",
          "--all          (Show everything there is)",
          "--x"
        )
      )
      assert(
        format(options, "--", columns = 30) == Seq(
          "",
          "--item <item>  (An item)",
          "--all          (Show everyth…)",
          "--x"
        )
      )
