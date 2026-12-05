package clip.completion

/** How to complete the value of a parameter.
  *
  * Completions are computed by the application itself, when it is invoked by
  * a shell completion script (see [[BashCompletion]]).
  */
enum Completer:
  /** No completion */
  case Empty

  /** Completion picked from a fixed set of words */
  case OneOf(alternatives: Iterable[String])

  /** Complete file names. This is delegated to the shell. */
  case Default

  /** Invoke a function to produce completions
    * @param complete
    *   Function that takes the context passed to the command (the value
    *   returned by its parent group) and the current (partial) input, and
    *   returns a sequence of possible completions. Any output it prints is
    *   discarded.
    */
  case Dynamic[A](complete: (A, String) => Iterable[String])
