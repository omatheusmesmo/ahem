---
title: Agent skill
description: The instructions for agents that ship inside the ahem CLI.
---

This is the text that `ahem skill install` writes to disk. It comes from the same files that are packaged in the CLI. Installing, updating and removing it is described on the [CLI page](/docs/cli/#agent-skill).

## TL;DR

- This page shows the skill that `ahem skill install` writes, for anyone who wants to read it first.
- To install, update or remove it, start at [Agent skill](/docs/cli/#agent-skill) on the CLI page.

{#for file in cdi:agentSkill.files}
## {=file.name}

````markdown
{=file.content.raw}
````
{/for}
