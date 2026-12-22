# ADR 0008: Connecting accounts

- Status: Accepted
- Date: 2026-12-22
- Decided by: Matheus Oliveira
- Issue: #273
- Related: [ADR 0001: Platform capabilities](0001-platform-capabilities.md), [Developer apps checklist](0001-developer-apps-checklist.md), [ADR 0002: Platform terms](0002-platform-terms.md), [ADR 0004: Instagram Login](0004-instagram-login-type.md), [ADR 0005: Multi-user isolation](0005-multi-user-isolation.md)

## Context

Connecting an account is the hardest part of using Ahem. Today each network needs a developer app, its client id and secret go into environment variables, the server restarts, and one public HTTPS address serves both the OAuth callback and the Instagram media. The goal is less friction without raising the risk of an account or an app being suspended.

The official terms and documentation were read again on 2026-12-22 for the questions a simpler setup raises. The findings are under [Evidence](#evidence), each marked Confirmed or Unconfirmed.

## Decision

1. **One developer app per network, owned by the person who uses it.** A single app operated by the project for every installation is ruled out. A client secret shipped in the binary or repository is forbidden or contrary to written rules on all four networks (Google: "Developer credentials may not be embedded in open source projects"). A central relay would need Meta App Review and Business Verification, Google OAuth verification, and on X the maintainer would pay for every post.
2. **App credentials and tokens are entered in the web UI and stored in the vault** (#274). Environment variables keep working.
3. **Two ways to connect, per network:** OAuth with the owner's app (X, YouTube, LinkedIn) and a pasted token (Instagram, own account, #275). The Instagram OAuth flow of [ADR 0004](0004-instagram-login-type.md) stays next to the pasted token.
4. **The OAuth callback address and the public media address become two settings** (#276). Only Instagram needs an address the network can reach.
5. **Invited users** connect LinkedIn through the instance app ([ADR 0005](0005-multi-user-isolation.md)) and bring their own app for X, YouTube and Instagram.

[ADR 0004](0004-instagram-login-type.md) is kept: Instagram Login. Meta now recommends Unified Login for new integrations and lists Instagram Login for existing ones. Unified Login needs a business portfolio and authorizes through Facebook Login for Business, which is more setup for the owner, and the dashboard token that item 3 relies on was read in the Instagram Login documentation. The question stays open: the choice stands until the live tests below or a later ADR change it.

LinkedIn API Terms section 2.2 says "do not require your Users to obtain their own Access Credentials to use your Application". It supports the shared instance app for invited users. How it applies to self-hosted operators who each register an app is not stated anywhere. The decision stands until the live tests below or a later ADR change it.

## Flow per network

This is the decided flow. The web UI setup and the pasted token are not built yet (#274, #275): until then the client id and secret are environment variables. The guides are #279.

| Network | What the owner does | What an invited user does | Lasts |
|---|---|---|---|
| X | Creates an app in the X Developer Console (confidential client), registers the callback address, buys credits and sets a spending limit, enters client id and secret in Ahem, authorizes | The same, with their own app and their own credits | Ahem renews it. A refresh token lasts about 6 months and is single use |
| LinkedIn | Creates an app tied to a LinkedIn Page with Sign In with LinkedIn and Share on LinkedIn, registers the callback address, enters client id and secret, authorizes. To let others in, turns on the shared app and does what [ADR 0005](0005-multi-user-isolation.md) asks before the first other user connects | Authorizes through the instance app. Creates no app | 60 days, no refresh token for self-serve apps: authorize again |
| Instagram | Needs a professional account. Creates a Meta app and adds the account to it, then pastes the 60 day token generated in the App Dashboard, or authorizes with OAuth. Sets the public media address | The same, with their own app. The public media address is the instance's | 60 days, Ahem renews it |
| YouTube | Creates a Personal Google Cloud project, enables the YouTube Data API, creates a web client with the callback address, enters client id and secret, authorizes | The same, with their own Personal project | Until revoked, or unused for 6 months |

## Consequences

- #274: setting up a developer app in the web UI, stored in the vault, per user.
- #275: the pasted Instagram token. No OAuth callback and no app secret in Ahem for that path. Publishing still needs the public media address.
- #276: two address settings and a cause shown for a failed connection.
- #277: expiry is shown and warned about. LinkedIn cannot renew itself.
- #278: X refresh tokens are single use, so two refreshes of one account must never run at the same time.
- #279: guides for the owner and for invited users.
- Each owner still has to create the developer apps. This ADR removes shell access and restarts, not the developer portals.

## Alternatives rejected

| Alternative | Why not |
|---|---|
| One developer app shipped with Ahem, secret in the binary or repository | Forbidden or contrary to written rules on all four networks |
| A central relay operated by the project that holds the secret | The maintainer would be the developer of record and hold users' data. Needs Meta App Review and Business Verification and Google OAuth verification, the maintainer would pay for every X post, and X has service bureau and white label clauses (whether a free relay counts as a service bureau is Unconfirmed) |
| Google device flow | It does not allow `youtube.upload`, still needs the client secret, and the Personal mode quick setup offers no TV client type |
| Device flow with the broader `youtube` scope | It can upload, but conflicts with the minimum scope rule (inferred conflict) |
| X Native App (public client, no secret) | A server declared as Native App would go against X's app type guidance (inference), and a redirect is still needed |
| LinkedIn native PKCE | Not self-serve: LinkedIn has to enable it, and it talks only to loopback addresses |
| Moving Instagram to Unified Login now | Needs a business portfolio and Facebook Login for Business. See above |
| Publishing through web intents and share links with no developer app | No documented way to attach media |

## Live tests still owed

Done on 2026-12-22: LinkedIn accepted a callback on a Tailscale HTTPS name (`https://<machine>.<tailnet>.ts.net/oauth/callback/linkedin`), which resolves only inside the tailnet, and an account was connected through it with a self-serve app (Sign In with LinkedIn using OpenID Connect and Share on LinkedIn). The instance was reachable only over the tailnet. No post was published in that test.

| Test | Networks | Issue |
|---|---|---|
| Is a callback host that resolves only inside a private network accepted? `ts.net` is on the public suffix list, which is what the written Google rule asks for, but no console test was made | X, Meta (and Google console) | #276 |
| Does the LinkedIn portal token generator offer `w_member_social` to a self-serve app? If it does, the pasted token path is added for LinkedIn in a follow-up | LinkedIn | #275 |
| With an App Dashboard token: publish one image and refresh the token once | Instagram | #275 |

## Evidence

Every claim below was checked on 2026-12-22, from official sources only. "Confirmed" carries a quoted sentence. "Unconfirmed" says what was tried. Meta pages are served in Portuguese: quotes are verbatim Portuguese followed by an English translation. Quotes from Google help pages and docs are from the page text converted from HTML. X, Google, LinkedIn and Microsoft Learn pages were fetched with plain HTTP. Meta pages return HTTP 400 to plain HTTP and were read with a text fetch tool. help.instagram.com returned only the words "Help Center". Remarks that an ADR does not record or discuss something describe the ADRs as they were before the additions of 2026-12-22.

### 1. Redirect URI rules

Common point: on the official pages read, no network says the redirect host must be reachable from the network's servers. None says it may be private either. Treat "a private-only host such as `*.ts.net` is allowed" as Unconfirmed for X, LinkedIn and Meta, and as consistent with the written syntax rules for Google.

#### X

| Claim | Status | Checked | Evidence |
|---|---|---|---|
| HTTPS in production, loopback by IP for development | Confirmed | 2026-12-22 | "Use `https://` in production" and "For local development, use `http://127.0.0.1` (not `localhost`)". https://docs.x.com/fundamentals/developer-apps |
| Up to 10 redirect URIs per app | Confirmed | 2026-12-22 | "Maximum of **10 callback URLs** per app". Same page (https://docs.x.com/fundamentals/developer-apps) |
| Exact match | Confirmed | 2026-12-22 | "URLs must match exactly (including trailing slashes)". Same page (https://docs.x.com/fundamentals/developer-apps) |
| Private-only host, public TLD, raw IP rules | Unconfirmed | 2026-12-22 | Read the apps page and both OAuth 2.0 PKCE pages: no such rule stated |

#### LinkedIn

| Claim | Status | Checked | Evidence |
|---|---|---|---|
| HTTPS, absolute URL, no fragment | Confirmed | 2026-12-22 | "Add the redirect (callback) URL via HTTPS to your server." and "URLs cannot include a #". https://learn.microsoft.com/en-us/linkedin/shared/authentication/authorization-code-flow (updated 2025-11-17) |
| Loopback HTTP only in the native PKCE flow, which LinkedIn must enable | Confirmed | 2026-12-22 | See section 2. https://learn.microsoft.com/en-us/linkedin/shared/authentication/authorization-code-flow-native |
| Localhost over HTTP in the standard flow, private hosts, IPs, TLDs, number of URIs | Unconfirmed | 2026-12-22 | Read both flow pages: not stated |

#### Meta (Instagram)

| Claim | Status | Checked | Evidence |
|---|---|---|---|
| HTTPS required for OAuth redirects | Confirmed (Facebook Login docs, not Instagram Login specifically) | 2026-12-22 | "A partir de 6 de outubro de 2018, todos os aplicativos serão obrigados a usar HTTPS." (From 6 October 2018 all apps must use HTTPS.) https://developers.facebook.com/docs/facebook-login/security (updated 2026-06-30) |
| HTTP localhost only in development mode | Confirmed, but old (2018 blog, Facebook Login) | 2026-12-22 | "You will still be able to use HTTP with "localhost" addresses, but only while your app is still in development mode." https://developers.facebook.com/blog/post/2018/06/08/enforce-https-facebook-login/ |
| Instagram redirect must match exactly | Confirmed | 2026-12-22 | "Isso deve corresponder exatamente a um dos URIs de base na sua lista de URIs OAuth válidos" (It must exactly match one of the base URIs in your list of valid OAuth URIs.) https://developers.facebook.com/docs/instagram-platform/instagram-api-with-instagram-login/business-login (updated 2026-03-13) |
| Private hosts, IPs, TLDs, number of URIs | Unconfirmed | 2026-12-22 | Read the two pages above and searched once: nothing found |

#### Google (YouTube)

| Claim | Status | Checked | Evidence |
|---|---|---|---|
| HTTPS except localhost | Confirmed | 2026-12-22 | "Redirect URIs must use the HTTPS scheme, not plain HTTP. Localhost URIs (including localhost IP address URIs) are exempt from this rule." https://developers.google.com/identity/protocols/oauth2/web-server (updated 2026-12-10) |
| No raw IPs except loopback | Confirmed | 2026-12-22 | "Hosts cannot be raw IP addresses. Localhost IP addresses are exempted from this rule." Same page (https://developers.google.com/identity/protocols/oauth2/web-server) |
| Public suffix TLD | Confirmed | 2026-12-22 | "Host TLDs (Top Level Domains) must belong to the public suffix list." Same page (https://developers.google.com/identity/protocols/oauth2/web-server) |
| `ts.net` is on the public suffix list | Confirmed (list, not a Google page) | 2026-12-22 | The list contains the line `ts.net` under "Tailscale Inc.". https://publicsuffix.org/list/public_suffix_list.dat |
| A `*.ts.net` redirect is accepted by the console | Unconfirmed | 2026-12-22 | It satisfies the written rules. No console test was made |
| Production apps should use domains they can verify | Confirmed | 2026-12-22 | "Only use domains you own". https://developers.google.com/identity/protocols/oauth2/production-readiness/policy-compliance (updated 2026-11-18). Personal use is excluded from "production" (section 3) |
| Number of redirect URIs per client | Unconfirmed | 2026-12-22 | Read the web-server page and the OAuth clients help page: no number |

### 2. Flows without a client secret or without a redirect

#### X

| Claim | Status | Checked | Evidence |
|---|---|---|---|
| Native App is a public client, no secret | Confirmed | 2026-12-22 | "Native App \| Public \| Mobile or desktop apps that can't secure secrets" and "Public clients use PKCE only." https://docs.x.com/fundamentals/developer-apps |
| Public clients get refresh tokens with `offline.access` | Confirmed | 2026-12-22 | "you can create an access token and refresh token (only if `offline.access` scope is requested)", followed by a public client token request and "This request will work for public clients". https://docs.x.com/fundamentals/authentication/oauth-2-0/user-access-token |
| Public and confidential clients call the API the same way | Confirmed | 2026-12-22 | "This request is the same for both public and confidential clients." Same page (https://docs.x.com/fundamentals/authentication/oauth-2-0/user-access-token). No page read restricts posting by public clients |
| A redirect is still needed | Confirmed | 2026-12-22 | Authorization code flow only: "We support authorization code with PKCE and refresh token as grant types". https://docs.x.com/fundamentals/authentication/oauth-2-0/authorization-code . No device flow is offered |
| Terms on choosing the app type honestly | Unconfirmed | 2026-12-22 | Searched Developer Agreement, Developer Policy, Developer Guidelines and apps page: nothing about app type. The guidance that exists: "for a server-side integration, choose **Web App** or **Automated App / Bot**." https://docs.x.com/fundamentals/authentication/oauth-2-0/oauth-1-0a-token-exchange . A server such as Ahem declared as Native App would go against that guidance (inference) |
| Developer Console can issue an OAuth 2.0 user token for your own account (no redirect) | Unconfirmed | 2026-12-22 | Developer Console and authentication FAQ pages describe no such button for OAuth 2.0 |

#### Google (YouTube)

| Claim | Status | Checked | Evidence |
|---|---|---|---|
| Device flow does NOT allow `youtube.upload` | Confirmed | 2026-12-22 | "The OAuth 2.0 flow for devices is supported only for the following scopes:" and the YouTube list is only `.../auth/youtube` and `.../auth/youtube.readonly`. https://developers.google.com/identity/protocols/oauth2/limited-input-device (updated 2026-11-19) |
| The broader `youtube` scope can upload | Confirmed | 2026-12-22 | `videos.insert` "Requires one of the following OAuth scopes" including `https://www.googleapis.com/auth/youtube`. https://developers.google.com/youtube/v3/docs/videos/insert (redirects to /youtube/data/..., updated 2026-12-03) |
| Using it conflicts with minimum scope | Confirmed rule, inferred conflict | 2026-12-22 | "You must request the narrowest scope necessary for your app's functionality". https://developers.google.com/identity/protocols/oauth2/production-readiness/sensitive-scope-verification |
| Device flow still needs the client secret | Confirmed | 2026-12-22 | Token polling parameters list "client_secret: The client secret for the provided client_id." Same device page (https://developers.google.com/identity/protocols/oauth2/limited-input-device) |
| Device flow works with a Personal project | Unconfirmed, evidence against the quick path | 2026-12-22 | The Personal onboarding says "Choose the platform for your OAuth client (Web application, Android, iOS, or Desktop app)", with no TV type. https://support.google.com/cloud/answer/15544987 . Whether a TV client can be added later on the Clients page is not stated |
| Desktop app client with loopback is a documented alternative | Confirmed | 2026-12-22 | "Desktop apps are public clients and cannot keep secrets", loopback `http://127.0.0.1:port`, and `client_secret` is "Optional" in the token exchange. https://developers.google.com/identity/protocols/oauth2/native-app (updated 2026-12-10). The listener must run on the machine with the browser (a CLI on the laptop, not a remote server) |
| Copy and paste (OOB) code | Confirmed removed | 2026-12-22 | "The manual copy/paste option ... is no longer supported." Same page (https://developers.google.com/identity/protocols/oauth2/native-app) |
| Client type must fit the platform | Confirmed | 2026-12-22 | "You must choose the client type that best matches the platform." https://developers.google.com/identity/protocols/oauth2/policies (modified 2026-08-05) |

#### LinkedIn

| Claim | Status | Checked | Evidence |
|---|---|---|---|
| Native PKCE without secret exists but is not self-serve | Confirmed | 2026-12-22 | "Once you have the app created, please reach out to your point of contact at LinkedIn, and we will enable PKCE OAuth 2 flow for your app." https://learn.microsoft.com/en-us/linkedin/shared/authentication/authorization-code-flow-native (updated 2023-04-03) |
| Loopback only | Confirmed | 2026-12-22 | "we will only communicate with loopback IPs" and "We will be supporting both HTTP and HTTPS loopback IPs." Same page (https://learn.microsoft.com/en-us/linkedin/shared/authentication/authorization-code-flow-native) |
| Developer Portal token generator: a token without Ahem implementing any redirect | Confirmed | 2026-12-22 | "The LinkedIn Developer Portal Token Generator Tool allows a quick and easy method for generating an access token to make authenticated API calls." and "Click "Copy token" to paste it into your application code." https://learn.microsoft.com/en-us/linkedin/shared/authentication/developer-portal-tools (updated 2025-10-08) |
| Whether the generator offers `w_member_social` for a self-serve app, and whether it is meant for routine production use | Unconfirmed | 2026-12-22 | Page only says "for reference during development activities" about the token information page |

#### Meta (Instagram)

| Claim | Status | Checked | Evidence |
|---|---|---|---|
| For your own account no login flow is needed at all | Confirmed | 2026-12-22 | "Se o app atender somente às suas contas profissionais do Instagram ou às contas que você gerencia, não será necessário implementar um fluxo de login." (If the app serves only your own or managed accounts, you do not need to implement a login flow.) You still configure business login in the dashboard to get the app ID, secret and tokens. https://developers.facebook.com/docs/instagram-platform/overview (updated 2026-10-29) |
| The App Dashboard issues 60 day tokens | Confirmed | 2026-12-22 | "Clique em Gerar token ao lado da conta do Instagram que você quer acessar." and "Os tokens de acesso do Painel de Apps são de longa duração e são válidos por 60 dias." (Click Generate token next to the account. App Dashboard tokens are long-lived, valid for 60 days.) https://developers.facebook.com/docs/instagram-platform/instagram-api-with-instagram-login/get-started (updated 2024-12-02) |
| Such a token can be refreshed without the app secret | Confirmed for long-lived tokens in general | 2026-12-22 | The refresh call takes only `grant_type=ig_refresh_token` and `access_token`. https://developers.facebook.com/docs/instagram-platform/reference/refresh_access_token/ (updated 2025-07-17) |
| Device login for Instagram | Unconfirmed | 2026-12-22 | Facebook Login for Devices exists (https://developers.facebook.com/docs/facebook-login/for-devices) but is Facebook Login; no page read offers it for Instagram Login. Read only the first part |

### 3. One shared developer app for every installation

Short answer: a client secret shipped in the binary or repository is forbidden or contrary to written rules on all four. A central relay holding the secret is a normal multi-user app in principle, but then the maintainer is the developer of record, holds users' data, and needs the reviews below.

#### X

| Claim | Status | Checked | Evidence |
|---|---|---|---|
| Credentials cannot be shared | Confirmed | 2026-12-22 | "You must keep all API keys or other access credentials private. You may not use, and may not encourage or facilitate others to use, API keys or other access credentials owned by others." https://docs.x.com/developer-terms/policy |
| No making keys available, no service bureau | Confirmed | 2026-12-22 | Restrictions include to "sublicense, distribute ... or otherwise transfer or provide access to" the Licensed Material, and "(e) provide use of the X API on a service bureau, rental or managed services basis ... or otherwise make available to a third party any token, key, password, or other login credentials to the X API". https://docs.x.com/developer-terms/agreement (Last Updated: April 27, 2026). Whether a free relay is a "service bureau" is Unconfirmed |
| White label | Confirmed | 2026-12-22 | ""White label" versions of a tool or service are not permissible. If you plan to "white label" versions of your application, you must notify and receive separate approval from us." Developer Policy (https://docs.x.com/developer-terms/policy) |
| Use case is binding | Confirmed | 2026-12-22 | "Your use case description is binding on you, and any substantive deviation from it may constitute a violation". Developer Policy (https://docs.x.com/developer-terms/policy) |
| Shared public client ID (no secret) in open source | Unconfirmed | 2026-12-22 | No page says whether a client ID is an "access credential" for this purpose |
| Cost falls on the app owner | Confirmed pricing, inferred allocation | 2026-12-22 | "Purchase credits upfront in the Developer Console. Credits are deducted as you make API requests." Post Create $0.015, with URL $0.200. https://docs.x.com/x-api/getting-started/pricing . With one shared app the maintainer pays for every user's posts |
| Review required for a relay | Confirmed scope of review | 2026-12-22 | "We review all proposed uses of the X developer platform to verify policy compliance". Update the use-case description and get approval. No other app review was found |

#### LinkedIn

| Claim | Status | Checked | Evidence |
|---|---|---|---|
| Secret cannot be shared, AND users should not be required to bring their own credentials | Confirmed | 2026-12-22 | "Keep your Access Credentials secret. Do not sell, share, transfer, or sublicense them to any other party other than your employees or independent contractors in accordance with Section 3.1 below. Do not try to circumvent them and do not require your Users to obtain their own Access Credentials to use your Application (for example, in an attempt to circumvent call limits)." Section 2.2, https://www.linkedin.com/legal/l/api-terms-of-use (Last revised December 13th, 2022) |
| How that applies to self-hosted software where each operator registers their own app | Unconfirmed | 2026-12-22 | No page addresses it. A reading: each operator is the developer of their own instance. Another: the Ahem project "requires Users to obtain their own Access Credentials". ADR 0002 did not record this clause |
| Self-serve limits for a relay | Confirmed | 2026-12-22 | "your Application is NOT expected to have more than 100,000 lifetime Users." and no more than "100,000 daily calls"; also "your Application DOES NOT rely on access to the APIs as a fundamental aspect of your business." Section 1.4, same page (https://www.linkedin.com/legal/l/api-terms-of-use) |
| No review for posting | Confirmed | 2026-12-22 | "Open Permissions are the only permissions that are available to all developers without special approval." and they "may be added via self-service". https://learn.microsoft.com/en-us/linkedin/shared/authentication/getting-access (updated 2025-06-26) |

Review needed for a LinkedIn relay: none beyond self-serve product enablement and a LinkedIn Page, plus the terms' own privacy policy and user agreement ("Your Application must include your own User agreement and privacy policy.").

#### Meta (Instagram)

| Claim | Status | Checked | Evidence |
|---|---|---|---|
| App secret never in client code or binaries | Confirmed | 2026-12-22 | "Essas solicitações incluem a chave secreta do app que você nunca deve expor no código do lado do cliente ou em um binário do app que possa ser descompilado. Não compartilhe a chave secreta do app com ninguém" (Never expose the app secret in client code or in a decompilable binary. Do not share it with anyone.) business-login page above (https://developers.facebook.com/docs/instagram-platform/instagram-api-with-instagram-login/business-login) |
| Sharing only with a Service Provider | Confirmed | 2026-12-22 | "Você deve proteger e não transferir, compartilhar ou solicitar IDs de usuário da Meta, tokens de acesso ou chaves secretas do app, mas pode compartilhar com um Provedor de Serviços" (Do not transfer, share or request user IDs, tokens or app secrets, except with a Service Provider.) Section 6.a.iv, https://developers.facebook.com/terms/ (updated 2026-02-03) |
| License not sublicensable | Confirmed | 2026-12-22 | "licença limitada, não exclusiva, não sublicenciável (exceto a Provedores de Serviços...)" (limited, non exclusive, non sublicensable license, except to Service Providers). Section 2.a, same page (https://developers.facebook.com/terms/) |
| Third-party accounts need App Review and Business Verification | Confirmed | 2026-12-22 | "Esse nível de acesso requer a análise do app e a verificação da empresa." (Advanced Access requires app review and business verification.) Overview page (https://developers.facebook.com/docs/instagram-platform/overview) |
| Business Verification is not needed when only role holders use the app | Confirmed | 2026-12-22 | "Caso o app seja utilizado somente por usuários que tiverem uma função nele, não será necessário fazer a verificação." https://developers.facebook.com/docs/development/release/business-verification (updated 2023-07-07) |
| Review contents | Confirmed | 2026-12-22 | App icon, privacy policy URL, business email, step-by-step reviewer instructions, screencast per permission, and "Confirme se o app pode ser carregado e testado externamente." (the app can be loaded and tested externally). https://developers.facebook.com/docs/instagram-platform/app-review (updated 2026-06-30) |
| Private apps get very little | Confirmed | 2026-12-22 | If reviewers cannot test because the app "usa uma intranet privada, não tem uma interface do usuário ou não implementou o Login do Facebook para Empresas", only `instagram_basic` and `instagram_manage_comments` can be requested (no publishing). Overview page (https://developers.facebook.com/docs/instagram-platform/overview) |

A relay that serves many users would also be a "Provedor de Tecnologia" (Tech Provider) under Section 5.b of the terms, with per-customer data separation duties.

#### Google (YouTube)

| Claim | Status | Checked | Evidence |
|---|---|---|---|
| No credentials in open source | Confirmed | 2026-12-22 | "Developer credentials may not be embedded in open source projects." Section 4.b, https://developers.google.com/terms (modified 2021-11-09) |
| Same for YouTube | Confirmed | 2026-12-22 | "you must not share or disclose your API Credentials to any other third party, allow access to or use of your API Credentials by any other third party, or embed your API Credentials in open source projects." III.D.1, https://developers.google.com/youtube/terms/developer-policies (updated 2026-11-06) |
| The generic "installed app secret is not secret" sentence does not override that | Confirmed both, inference on precedence | 2026-12-22 | "(In this context, the client secret is obviously not treated as a secret.)" https://developers.google.com/identity/protocols/oauth2 . The two clauses above are specific about open source |
| No sublicensing | Confirmed | 2026-12-22 | "Sublicense an API for use by a third party." is prohibited. Google APIs ToS (https://developers.google.com/terms) |
| Relay needs OAuth verification | Confirmed process | 2026-12-22 | Verification "includes checking exceptions, complying with branding, verifying domain ownership ... providing detailed justification and a video demonstration for sensitive scopes." Sensitive scope verification page (updated 2026-11-18). Brand verification "typically takes 2-3 business days" |
| No security assessment (CASA) | Confirmed by absence | 2026-12-22 | Assessment applies to restricted scopes. The restricted scope list (https://support.google.com/cloud/answer/13464325) has no YouTube Data API scope (only `dataportability.youtube.*`) |
| Exact sensitivity of `youtube.upload` and `youtube.readonly` | Unconfirmed | 2026-12-22 | The pages read do not classify them; they give "deleting a YouTube video" as a sensitive example. The console shows the class |
| Exemptions that cover one owner | Confirmed | 2026-12-22 | Personal mode, or "fewer than 100 users", need no verification. https://support.google.com/cloud/answer/13464323 |
| Shared quota | Confirmed | 2026-12-22 | "default limits of 100 uploads per day and 100 per minute per project" (videos.insert page) (https://developers.google.com/youtube/v3/docs/videos/insert); more quota: "you must first complete an audit". https://developers.google.com/youtube/v3/guides/quota_and_compliance_audits (updated 2026-11-23) |

#### Review needed for a relay, summary

| Network | Required |
|---|---|
| X | Updated, approved use case; paid credits for all users; service bureau and white label risk |
| LinkedIn | Self-serve only (no review), 100,000 lifetime user ceiling |
| Meta | App Review (Advanced Access) plus Business Verification |
| Google | OAuth brand and sensitive scope verification, verified domain, demo video; audit only for more quota; no CASA |

### 4. Instagram: publishing without a public media URL

#### Instagram (Instagram Login)

| Claim | Status | Checked | Evidence |
|---|---|---|---|
| Resumable upload is still only for Facebook Login for Business | Confirmed (ADR 0004 holds) | 2026-12-22 | "upload_type=resumable ... Apenas para apps que implementaram o Login do Facebook para Empresas." (Only for apps that implemented Facebook Login for Business.) https://developers.facebook.com/docs/instagram-platform/instagram-api-with-instagram-login/content-publishing (updated 2026-10-20) |
| Instagram Login column lists only graph.instagram.com, no rupload | Confirmed | 2026-12-22 | Host table on the same page (https://developers.facebook.com/docs/instagram-platform/instagram-api-with-instagram-login/content-publishing): `rupload.facebook.com` appears only for the two Facebook Login based configurations (one of them is Unified Login) |
| Media must be public | Confirmed | 2026-12-22 | "as mídias precisam estar hospedadas em um servidor publicamente acessível no momento da tentativa." (Media must be on a publicly accessible server at the time of the attempt.) Same page (https://developers.facebook.com/docs/instagram-platform/instagram-api-with-instagram-login/content-publishing) |
| Images have no resumable path | Confirmed for the documented flow | 2026-12-22 | Images use `image_url`; the resumable session is described for video files only |
| Unified Login is now the recommended setup | Confirmed | 2026-12-22 | "A API do Instagram com login unificado é recomendada para novas integrações." and Instagram Login is listed for "Integrações existentes de Login do Instagram". Overview page (https://developers.facebook.com/docs/instagram-platform/overview). Unified Login needs a business portfolio and authorizes through Facebook Login for Business. ADR 0004 does not discuss this |

### 5. Official fallbacks without a developer app

#### X

| Claim | Status | Checked | Evidence |
|---|---|---|---|
| Web intent `https://x.com/intent/tweet` (the documented path is `intent/tweet`, not `intent/post`) | Confirmed | 2026-12-22 | "A Post Web Intent makes it easy for your site visitors to compose and post a Post". https://docs.x.com/x-for-websites/post-button/guides/web-intent |
| Carries text, url, hashtags, via, related, in_reply_to. No media parameter | Confirmed | 2026-12-22 | Parameter table on that page. Text "should not exceed 280 characters when combined with any passed hashtags, via, or url parameters". The person edits and presses post |

#### LinkedIn

| Claim | Status | Checked | Evidence |
|---|---|---|---|
| Share Plugin (JavaScript button) carries one URL | Confirmed | 2026-12-22 | "Modify the data-url to include your favorite link, or leave it blank and let your users craft their own shares!" https://learn.microsoft.com/en-us/linkedin/consumer/integrations/self-serve/plugins/share-plugin (updated 2023-05-08) |
| `linkedin.com/sharing/share-offsite/?url=` as a documented URL | Unconfirmed | 2026-12-22 | Not on the Share Plugin page; two web searches on Microsoft Learn and linkedin.com found only a user Q&A thread |
| Prefilling text or media | Unconfirmed | 2026-12-22 | No documented parameter found |

#### Instagram

| Claim | Status | Checked | Evidence |
|---|---|---|---|
| Sharing to Feed, Stories and Reels exists for Android and iOS apps only | Confirmed for feed, stories, reels (Android) | 2026-12-22 | Feed: "Ao usar os intents implícitos do Android e os links universais ou a interação de documentos do iOS, o seu aplicativo pode transferir fotos e vídeos para o aplicativo do Instagram." https://developers.facebook.com/docs/instagram-platform/sharing-to-feed . Stories needs a Facebook app ID: https://developers.facebook.com/docs/instagram-platform/sharing-to-stories . Reels needs a published Meta app ID: https://developers.facebook.com/documentation/android/sharing-to-reels-instagram |
| Web intent or share URL for Instagram | Unconfirmed (none found) | 2026-12-22 | One search of developers.facebook.com and help.instagram.com |

#### YouTube

| Claim | Status | Checked | Evidence |
|---|---|---|---|
| Prefilled upload link | Unconfirmed (none found) | 2026-12-22 | Only manual upload help was found (https://support.google.com/youtube/answer/57407); no documented URL parameters |

A self-hosted web UI cannot attach media to any of these links. The practical no-app fallback for media is "download the file, copy the text, post by hand".

### 6. Token lifetimes that force a reconnect

#### X

| Claim | Status | Checked | Evidence |
|---|---|---|---|
| Access token 2 hours, refresh token about 6 months, single use | Confirmed | 2026-12-22 | "Access token: 2 hours. Refresh token: about 6 months, single-use" https://docs.x.com/fundamentals/authentication/oauth-2-0/oauth-1-0a-token-exchange . This settles the rotation question ADR 0001 left open |
| Does each rotation restart the 6 months | Unconfirmed | 2026-12-22 | Not stated (likely, since a new token is issued) |

#### LinkedIn

| Claim | Status | Checked | Evidence |
|---|---|---|---|
| Still 60 days | Confirmed | 2026-12-22 | "Currently, all access tokens are issued with a 60-day lifespan." authorization-code-flow page (https://learn.microsoft.com/en-us/linkedin/shared/authentication/authorization-code-flow) |
| No refresh token for self-serve | Confirmed | 2026-12-22 | "Programmatic refresh tokens are available for a limited set of partners." Same page (https://learn.microsoft.com/en-us/linkedin/shared/authentication/authorization-code-flow) (updated 2025-11-17) |
| Silent re-authorization | Confirmed | 2026-12-22 | Authorization screen is bypassed when "The member is still logged into www.linkedin.com" and "The member's current access token has not expired". Same page (https://learn.microsoft.com/en-us/linkedin/shared/authentication/authorization-code-flow) |

#### Instagram

| Claim | Status | Checked | Evidence |
|---|---|---|---|
| 60 days, refreshable from 24 hours old, dies if not refreshed | Confirmed | 2026-12-22 | "Se um token não for atualizado em 60 dias, ele expirará e não poderá mais ser atualizado." (If not refreshed within 60 days it expires.) business-login page (https://developers.facebook.com/docs/instagram-platform/instagram-api-with-instagram-login/business-login) |
| Unused permissions may be cut after 28 days | Confirmed | 2026-12-22 | "Podemos suspender ou encerrar o acesso de seu App a qualquer API da Plataforma, permissões ou recursos que o App não tenha usado ou acessado em um período de 28 dias" Section 7.e.iii (https://developers.facebook.com/terms/) |

#### Google

| Claim | Status | Checked | Evidence |
|---|---|---|---|
| Refresh token dies after 6 months unused; 100 per account per client | Confirmed | 2026-12-22 | "The refresh token has not been used for six months." and "There is currently a limit of 100 refresh tokens per Google Account per OAuth 2.0 client ID." https://developers.google.com/identity/protocols/oauth2 (updated 2026-11-19) |
| 7 days only for External plus Testing; none of it for Personal | Confirmed | 2026-12-22 | "Personal mode apps do not require OAuth app verification, are not subject to the OAuth user cap or 7-day test user token expiration". https://support.google.com/cloud/answer/15549945 |
| Idle OAuth clients can be deleted after 6 months | Confirmed | 2026-12-22 | "Google reserves the right to delete unused OAuth clients if the client is inactive for at least 6 months." OAuth policies page (https://developers.google.com/identity/protocols/oauth2/policies). Not in ADR 0002 |
| API project inactive 90 days can be curtailed | Confirmed (already in ADR) | 2026-12-22 | "if your API Project has been inactive for 90 consecutive days". YouTube Developer Policies (https://developers.google.com/youtube/terms/developer-policies) |

### 7. Changes since 2026-12-17 in "Documents read"

No page with a printed date shows a date after 2026-12-17 in ADR 0002's list. Undated pages cannot be compared.

#### X

| Document | Date now | Change |
|---|---|---|
| Developer Policy | not printed | cannot tell |
| Rate limits, Media introduction | not printed | cannot tell |
| Automation Rules (ADR: Unconfirmed, HTTP 403) | "Updated April 2026" | now readable at https://help.x.com/en/rules-and-policies/x-automation . Relevant: "Use non-API-based forms of automation, such as scripting the x website" is a Don't that "may result in the permanent suspension"; no "duplicative or substantially similar posts on one account or over multiple accounts"; AI reply bots need prior written approval; "You may not like posts or hide replies in an automated manner." Matches ADR 0002 product rules |
| Changelog | newest entry 2026-12-21 (chat keys error) | not a terms change |

#### LinkedIn

| Document | Date now | Change |
|---|---|---|
| API Terms of Use | December 13th, 2022 | none |
| Marketing API Program Terms | July 25, 2025 | none |
| User Agreement | Effective November 3, 2025 | none |
| Professional Community Policies | not printed | cannot tell |
| Rate limiting | 2025-08-20 | none |
| Profile API | 2026-04-30 | none |
| Share on LinkedIn | 2025-02-05 (ADR: not printed) | before baseline |

#### Meta

| Document | Date now | Change |
|---|---|---|
| Platform Terms | 2026-02-03 | none |
| Developer Policies | 2026-12-01 | none |
| Instagram Platform Overview | 2026-10-29 | none |
| Content Publishing | 2026-10-20 | none |
| Instagram Terms of Use | unreadable | Unconfirmed |

#### Google

| Document | Date now | Change |
|---|---|---|
| YouTube API Services ToS | 2026-11-06 (ADR: not printed) | before baseline |
| Developer Policies | 2026-11-06 (ADR: not printed) | before baseline |
| Terms revision history | newest entry December 15, 2026 | before baseline |
| API Services User Data Policy | February 15, 2024 | none |
| Branding Guidelines | 2026-12-15 | none |
| Quota calculator | 2026-12-03 (ADR: not printed) | before baseline |
| Data API revision history (not a terms page) | December 21, 2026 entry | new: "Added the statistics.impressionCount property to the posts resource to report lifetime post impressions". https://developers.google.com/youtube/v3/revision_history . Not a terms change |
