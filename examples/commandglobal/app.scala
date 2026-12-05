// Options of a group are normally given right after the group's name, before
// its subcommand. Some options however, such as `--verbose`, are natural to
// write anywhere on the command line. You can mark such options as `global`:
// they are then also accepted after any subcommand of the command which
// declares them. Their value is still passed to that command.
//snippet:start
@clip.group()
def app(
    @clip.arg("--verbose", global = true, help = "Print more information")
    verbose: Boolean = false
): Boolean = verbose

@clip.command(help = "Fetch a URL")
def fetch(@clip.context verbose: Boolean, url: String) =
  if verbose then println(s"fetching $url...")
  println("done")

def main(args: Array[String]): Unit = clip.main(this, args)
//snippet:end

/* usage snippet
$ ./app --verbose fetch example.org
fetching example.org...
done
*/

/* usage snippet
$ ./app fetch example.org --verbose
fetching example.org...
done
*/

// Global options are only accepted after the command which declares them, not
// before it. A subcommand can declare an option with the same name, which then
// takes precedence over the global one for that subcommand and its own
// subcommands.
//
// The help message of a subcommand lists the global options it accepts:

/* usage snippet
$ ./app fetch --help
Usage: app fetch [options] url

Fetch a URL

Positional arguments:
  url

Options:
  --help     Show help message

Global options:
  --verbose  Print more information
*/
