package clip.completion

/** A completion candidate.
  *
  * @param value
  *   The text that replaces the word being completed
  * @param label
  *   How the candidate is shown in a list of candidates (e.g. an option
  *   followed by the type of its argument)
  * @param help
  *   A short description, shown next to the label
  */
case class Candidate(value: String, label: String, help: String = "")
object Candidate:
  def apply(value: String): Candidate = Candidate(value, value)

/** The result of completing a word.
  *
  * @param candidates
  *   The candidates for the word
  * @param prefix
  *   A part of the word being completed which is not included in the
  *   candidates. E.g. when completing `--opt=val`, candidates are the values
  *   for `--opt`, and the prefix is `--opt=`.
  * @param files
  *   Whether the shell should complete file names
  */
case class Completions(
    candidates: Seq[Candidate] = Seq(),
    prefix: String = "",
    files: Boolean = false
)

/** The name of the environment variable which, when set, makes an application
  * print completions instead of running.
  *
  * The name contains the application's name, so that a clip application run
  * by another one while it is completing (e.g. from a dynamic completer) is
  * not affected.
  */
def envVar(app: String): String =
  val name = app.toUpperCase.map(c => if c.isLetterOrDigit then c else '_')
  s"_${name}_COMPLETE"

/** Split a command line into words, in a similar way to a shell.
  *
  * Words are separated by whitespace, and quotes and backslashes can be used
  * to include whitespace in words. Expansions are not supported.
  *
  * @return
  *   the complete words, and the last, partial word (empty if the line ends
  *   with whitespace)
  */
def splitLine(line: String): (Seq[String], String) =
  val words = collection.mutable.ListBuffer.empty[String]
  val word = StringBuilder()
  var inWord = false
  var quote: Char = 0 // the current quote character, if any

  var i = 0
  while i < line.length do
    val c = line(i)
    if quote == '\'' then
      if c == '\'' then quote = 0 else word += c
    else if quote == '"' then
      if c == '"' then quote = 0
      else if c == '\\' && i + 1 < line.length && "\"\\$`".contains(
          line(i + 1)
        )
      then
        i += 1
        word += line(i)
      else word += c
    else if c.isWhitespace then
      if inWord then
        words += word.result()
        word.clear()
        inWord = false
    else
      inWord = true
      if c == '\'' || c == '"' then quote = c
      else if c == '\\' && i + 1 < line.length then
        i += 1
        word += line(i)
      else word += c
    i += 1
  end while

  (words.result(), if inWord then word.result() else "")
end splitLine
