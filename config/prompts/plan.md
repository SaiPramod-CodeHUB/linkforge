Write the artifact "plan" as YAML: {tasks: [{id, title, needs, paths, criteria, parameters,
instructions}]}.

- paths: every file or glob the task may write. Tasks that do not depend on each other must not
  share a path, because they run at the same time.
- For an existing system, only change files that the impact analysis lists, or add new ones.
- criteria: acceptance criteria that this task is responsible for. Each criterion needs a task.
- parameters: copy the spec parameters that the task needs. The task author sees nothing else.
- instructions: enough for someone who sees only this task and the current code. Name the types and
  signatures that other tasks rely on.
