---
title: Connect your accounts as an invited user
description: What to do after somebody invites you to their Ahem instance.
---

Somebody runs an Ahem instance and sent you an invitation link. Your publications, media, accounts and developer apps are yours: the other users, the administrator included, do not see them through the application. Whoever runs the server can read its database and files ([Users and invitations](/docs/self-hosting/users/)).

## TL;DR

1. Open the invitation link, choose a username and a passphrase of at least 20 characters, add Ahem to your authenticator app and store the 10 recovery codes.
2. LinkedIn: press **Connect LinkedIn** on the **Accounts** page, if the administrator shares their app.
3. X, YouTube and Instagram: create your own developer app with the guide of each network and enter it on the **Accounts** page.
4. Nobody else sees your accounts, publications or apps through the application.

## Accept the invitation

1. Open the link. It works once and expires (seven days by default). Fill **Username** and **Password (a long passphrase)**, at least 20 characters, repeat it and press **Continue**.
2. Add Ahem to your authenticator app with the QR code, type the **6-digit verification code** and press **Create my account**. The codes use SHA-256: an app that only supports SHA-1 shows codes that Ahem refuses.
3. Store the 10 recovery codes. They are shown once. Then **Sign in**.

Connecting accounts needs the `approver` role. If the **Accounts** page shows no buttons to connect, ask the administrator for it.

Use Ahem at the address the administrator gave you, the same one the invitation link had. A connection is finished with your sign-in, so the network has to send your browser back to that address.

To use the command line or an MCP client with your account, read [If you were invited](/docs/self-hosting/invited/).

## LinkedIn: one click

If the administrator shares their LinkedIn app, the LinkedIn panel of **Accounts** has a **Connect LinkedIn** button and you create no app:

1. Press **Connect LinkedIn** (**Connect LinkedIn with the instance app** if you also added an app of your own).
2. If asked to **Confirm your identity**, enter your code.
3. Sign in to LinkedIn and press **Allow** ([Authorization Code Flow](https://learn.microsoft.com/en-us/linkedin/shared/authentication/authorization-code-flow), checked 2026-12-23).

The connection lasts 60 days and you renew it with **Reconnect** on the account: Ahem warns you before the date ([When a connection ends](/docs/networks/#when-a-connection-ends)). If there is no button, the administrator has not shared the app. Ask them, or make your own app with the [LinkedIn guide](/docs/networks/linkedin/).

## X, YouTube and Instagram: your own app

For these three you register your own developer app and enter it in Ahem ([ADR 0005](https://github.com/omatheusmesmo/ahem/blob/main/docs/adr/0005-multi-user-isolation.md)):

| Network | Why |
| --- | --- |
| X | X bills the owner of the app, the use case of an app is described by its owner, and apps are reported to be suspended together with the owning account. |
| YouTube | A Personal Google Cloud project works only for the account that made it, and an External one needs verification and has user and token limits. The upload quota is per project. |
| Instagram | A shared app works only for accounts added to it, in a grey area of the Meta Platform Terms. Accounts of other people need App Review and Business Verification. The administrator can share theirs, but it is off by default. |

Follow the walkthrough of each network. In Ahem, your panel shows the **Redirect URL to register in your developer app**: use that one. Skip the parts about environment variables, which are the administrator's.

- [X](/docs/networks/x/): you buy your own credits. Set your own limit in Ahem under **Settings**, **X monthly budget**, **Save budget**.
- [YouTube](/docs/networks/youtube/): your own Personal project, with your own Google Account.
- [Instagram](/docs/networks/instagram/): your own Meta app and a professional account. Pasting a token is the shortest way, and needs no app secret in Ahem. Meta downloads your media from the public media address of the instance, which the administrator sets.

The suggested use-case descriptions in the guides say the tool is run by you alone. That is not the case here, so describe your use truthfully: you use an instance that somebody else runs.

## Before you hand over credentials

Ahem stores your client secret and tokens encrypted, but the administrator runs the server and holds the key. The networks' terms ask you to keep credentials to yourself (all checked 2026-12-22):

- X: [Developer Agreement](https://docs.x.com/developer-terms/agreement) (no making tokens, keys or other credentials available to a third party).
- Meta: [Business login](https://developers.facebook.com/docs/instagram-platform/instagram-api-with-instagram-login/business-login) (do not share the app secret with anyone).
- Google: [YouTube Developer Policies](https://developers.google.com/youtube/terms/developer-policies), section III.D.1 (do not let another third party use your API credentials).

How these apply to an instance that somebody else runs is not stated on any page read. Decide before you enter them, and only use an instance run by somebody you trust.

## Leaving

**Disconnect…** on an account deletes its tokens and the metrics read from the network. To remove your app, disconnect its accounts first, then **Remove your app**. You can also revoke the access at the network. Deleting your user is something the administrator does.
