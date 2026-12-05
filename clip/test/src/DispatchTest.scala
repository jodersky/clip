import utest.*

import clip.dispatch.Command
import clip.dispatch.Param
import clip.dispatch.InvocationResult

object DispatchTest extends TestSuite:

  def testInvoke(cmd: clip.dispatch.Command[Any, ?], args: Iterable[String]) =
    clip.dispatch.invokeRaw(cmd, (), args)._2

  val tests = Tests:
    test("simple command"):
      val cmd = Command(
        name = "example",
        help = "An example group",
        listChildren = () => List.empty,
        getChild = _ => None,
        params = List(
          Param(List("--count", "-c"))
        ),
        invoke = (_, _, _) => InvocationResult.Success("ok"),
        terminal = true,
      )

      assert(testInvoke(cmd, List()).isSuccess)
      assert(testInvoke(cmd, List("onetoomany")) == InvocationResult.ParamError(
        unknown = Seq("onetoomany")
      ))

      assert(testInvoke(cmd, List("--count")).isSuccess)
      assert(testInvoke(cmd, List("--foo")) == InvocationResult.ParamError(
        unknown = Seq("--foo")))

    test("nested command")
      val subcmd1 = Command(
        name = "sub",
        invoke = (_, ctx: String, _) => InvocationResult.Success(ctx + " sub1"),
      )
      val subcmd2 = Command(
        name = "sub2",
        invoke = (_, ctx: String, _) => InvocationResult.Success(ctx + " sub2")
      )

      val cmd = Command(
        name = "example",
        listChildren = () => List(subcmd1, subcmd2),
        getChild = name => if name == "sub1" then Some(subcmd1) else if name == "sub2" then Some(subcmd2) else None,
        invoke = (_, _, _) => InvocationResult.Success("parent"),
        terminal = false
      )

      assert(testInvoke(cmd, List()) == InvocationResult.MissingCommand())
      assert(testInvoke(cmd, List("sub1")) == InvocationResult.Success("parent sub1"))
      assert(testInvoke(cmd, List("sub2")) == InvocationResult.Success("parent sub2"))
      assert(testInvoke(cmd, List("sub1", "extra")) == InvocationResult.ParamError(
        unknown = Seq("extra")
      ))
      assert(testInvoke(cmd, List("unknown")) == InvocationResult.UnknownCommand("unknown"))
      // an unknown option on a group is reported as such, not as a command
      assert(testInvoke(cmd, List("--foo", "sub1")) == InvocationResult.ParamError(
        unknown = Seq("--foo")
      ))

    test("help lists entries in declaration order, grouped by section"):
      def cmd(name: String, section: String = "") = Command(
        name = name,
        help = s"$name help",
        invoke = (_, _, _) => InvocationResult.Success(()),
        section = section
      )
      val children = List(
        cmd("zeta"),
        cmd("gc", "Maintenance"),
        cmd("alpha"),
        cmd("fsck", "Maintenance")
      )
      val root = Command(
        name = "app",
        listChildren = () => children,
        params = List(
          Param(List("input"), help = "input help"),
          Param(List("--zz"), help = "zz help"),
          Param(List("--net"), help = "net help", section = "Network"),
          Param(List("--aa"), value = clip.dispatch.ArgValue.Flag, help = "aa help"),
          Param(
            List("--color"),
            help = "color help",
            section = Param.SecondarySection
          ),
          Param(List("--help"), value = clip.dispatch.ArgValue.Flag, help = "help help")
        ),
        invoke = (_, _, _) => InvocationResult.Success(()),
        terminal = false
      )

      val buffer = java.io.ByteArrayOutputStream()
      val out = java.io.PrintStream(buffer)
      clip.dispatch.help2(out, root, Seq("app"))
      out.flush()

      val expected =
        """|Usage: app [options] input <command> [<args>...]
           |
           |Commands:
           |  zeta             zeta help
           |  alpha            alpha help
           |
           |Maintenance:
           |  gc               gc help
           |  fsck             fsck help
           |
           |Positional arguments:
           |  input            input help
           |
           |Options:
           |  --zz <value>     zz help
           |  --aa             aa help
           |  --help           help help
           |
           |Network:
           |  --net <value>    net help
           |
           |Other options:
           |  --color <value>  color help
           |""".stripMargin
      val actual = buffer.toString().linesIterator.mkString("\n", "\n", "\n").tail
      assert(actual == expected)
