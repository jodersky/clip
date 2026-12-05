// Sometimes a named parameter should work both as a flag and with a value. For
// example, `--jobs` could mean "run in parallel", and `--jobs=4` "run in
// parallel, with 4 jobs".
//
// Such a parameter is declared with the type `Boolean | T`, usually with a
// default of `false`. If the parameter isn't given, its value is the default.
// If it is given without a value, its value is `true`. Otherwise, the value is
// read as a `T`.
//snippet:start
@clip.command()
def app(
    input: String,
    @clip.arg("--jobs", help = "Run in parallel, with the given number of jobs")
    jobs: Boolean | Int = false
): Unit =
  jobs match
    case false  => println(s"processing $input sequentially")
    case true   => println(s"processing $input with one job per CPU")
    case n: Int => println(s"processing $input with $n jobs")

def main(args: Array[String]): Unit = clip.main(this, args)
//snippet:end

/* usage snippet
$ ./app input.txt
processing input.txt sequentially
*/

/* usage snippet
$ ./app --jobs input.txt
processing input.txt with one job per CPU
*/

/* usage snippet
$ ./app --jobs=4 input.txt
processing input.txt with 4 jobs
*/

// The value can only be given after an `=`. Otherwise it would be ambiguous: in
// `--jobs 4 input.txt`, `4` could be the value of `--jobs` or the positional
// argument `input`. Clip always treats it as the latter:

/* usage snippet
$ ./app --jobs 4 input.txt
unknown argument: input.txt
run with --help for more information
*/

// The help message shows that the value is optional:

/* usage snippet
$ ./app --help
Usage: app [options] input

Positional arguments:
  input

Options:
  --jobs[=<integer>]    Run in parallel, with the given number of jobs
  --help                Show help message

Other options:
  --color <mode>        Set color mode (auto, always, never)
  --completion <shell>  Generate shell completion script
*/
