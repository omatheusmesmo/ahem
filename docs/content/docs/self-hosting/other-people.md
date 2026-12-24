---
title: Letting other people use your instance
description: What changes when you invite others, in particular when you share your LinkedIn app.
---

This page is for the person who runs the instance. Invite only people you trust: you run the server, so you can read what they store. [Users and invitations](/docs/self-hosting/users/) has roles, limits, disabling and deleting.

## TL;DR

1. Let the person reach the web UI at `AHEM_PUBLIC_BASE_URL`, over a private network or a tunnel with a sign-in.
2. On the **Users** page, fill **E-mail address** and **Role**, and choose **Create invitation**.
3. Pass the link along.
4. Send them [Connect your accounts as an invited user](/docs/networks/invited-users/).
5. Before you [share your LinkedIn app](#share-your-linkedin-app), change its description and publish a user agreement and a privacy policy.

## Let them reach the instance

Invited users need the web UI, at the same address as `AHEM_PUBLIC_BASE_URL`: the invitation link is built from it, and finishing a connection needs their sign-in there. Do not publish the whole server on the internet ([Public access](/docs/self-hosting/public-access/)). Two ways to let them in:

- **A private network.** With Tailscale, you can share one machine with a person outside your tailnet. They reach it by its full `<machine>.<tailnet>.ts.net` name ([Tailscale sharing](https://tailscale.com/kb/1084/sharing), checked 2026-12-23). The page says nothing about the `https` certificate for a shared machine, so try it first.
- **A tunnel with a sign-in in front.** [Hardened deployment](/docs/self-hosting/hardened-deployment/) uses Cloudflare Tunnel and Access: add each person's e-mail address to the allow list.

Then invite them on the **Users** page: **E-mail address**, **Role**, **Create invitation**, and pass the link along. Choose `approver` for somebody who has to connect accounts and approve their own publications. Send them [Connect your accounts as an invited user](/docs/networks/invited-users/).

## Which apps you share

| Network | What an invited user uses |
| --- | --- |
| LinkedIn | Your app, if you share it. Otherwise their own. |
| X, YouTube | Always their own. The server refuses to start with a shared app for them. |
| Instagram | Their own. `AHEM_NETWORKS_INSTAGRAM_SHARED_APP_ENABLED` exists and is off; an Instagram app is meant for the accounts of its owner ([ADR 0005](https://github.com/omatheusmesmo/ahem/blob/main/docs/adr/0005-multi-user-isolation.md)). |

## Share your LinkedIn app

The shared app is the one of the server, set by environment variables. An app saved on the Accounts page belongs only to the user who saved it. In `deploy/.env`:

```dotenv
AHEM_NETWORKS_LINKEDIN_ENABLED=true
AHEM_NETWORKS_LINKEDIN_CLIENT_ID=<your-client-id>
AHEM_NETWORKS_LINKEDIN_CLIENT_SECRET=<your-client-secret>
AHEM_NETWORKS_LINKEDIN_SHARED_APP_ENABLED=true
```

Restart the server. If you connected your own account with an app saved in the web UI, it keeps working with that app.

Before the first other person connects through it:

- **Change the description of the app.** In the LinkedIn developer portal, it can no longer say that the app is for personal use ([ADR 0005](https://github.com/omatheusmesmo/ahem/blob/main/docs/adr/0005-multi-user-isolation.md)).
- **Have a user agreement and a privacy policy.** LinkedIn requires both of your application ([API Terms of Use](https://www.linkedin.com/legal/l/api-terms-of-use), section 5.1, last revised 2022-12-13, checked 2026-12-23).
- **Be ready to report a security incident within 24 hours**, to `security@linkedin.com`, when it could affect LinkedIn content, services or members. That now includes other members' data (same terms, section 7.1.d, checked 2026-12-23).
- **Know that the call limits are shared.** A daily limit applies to the application, over all its users, and another to each member. Both reset at midnight UTC ([Rate Limiting](https://learn.microsoft.com/en-us/linkedin/shared/api-guide/concepts/rate-limits), checked 2026-12-23). For Share on LinkedIn the page lists 150 requests a day for each member and 100,000 for the application ([source](https://learn.microsoft.com/en-us/linkedin/consumer/integrations/self-serve/share-on-linkedin), checked 2026-12-23). The developer portal shows the usage on the **Analytics** tab, and Developer Admins get an e-mail when the application passes 75% of a limit.
- **Stay within the self-serve terms**: not expected to have more than 100,000 lifetime users ([API Terms of Use](https://www.linkedin.com/legal/l/api-terms-of-use), section 1.4, checked 2026-12-23).

LinkedIn's terms also say not to require your users to obtain their own access credentials (section 2.2, checked 2026-12-22), which is why sharing the app is allowed.

## What else is shared

- The daily publishing limit and the YouTube quota belong to the account at the network, so users who connect the same one share them.
- Each user has their own X budget and webhook. Your instance webhook keeps the security alerts.
- Instagram media of every user is served from your public media address.
