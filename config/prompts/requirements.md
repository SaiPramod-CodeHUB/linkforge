Turn the request into the artifact "spec", as YAML with these keys: title, kind (greenfield or
brownfield), problem, outOfScope, assumptions, questions, parameters, acceptanceCriteria, risks,
impactSeeds.

- questions: {id, question, whyItMatters, options, recommended, answer}. Ask only when different
  answers would lead to different software. Copy "answer" from the input "answers". Leave it empty
  when there is none. Never answer a question yourself.
- parameters: names and text values that follow from the answers, such as limits.
- acceptanceCriteria: {id, text}. Each must be checkable by an automated test. Use a new id prefix
  that no existing test tag uses.
- risks: {risk, mitigation}.
- impactSeeds: names of existing Java types that must change. Empty for a new system.
