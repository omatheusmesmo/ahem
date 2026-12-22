---
title: Agent skill
description: The instructions for agents that ship inside the ahem CLI.
---

This is the text that `ahem skill install` writes to disk. It comes from the same files that are packaged in the CLI. Installing, updating and removing it is described on the [CLI page](/docs/cli/#agent-skill).

{#for file in cdi:agentSkill.files}
## {=file.name}

````markdown
{=file.content.raw}
````
{/for}
