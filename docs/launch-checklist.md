# Launch checklist

Tick each item on the real deployed site, not only locally. Items marked (not yet done) have not been done or tested at the time of writing.

## Before going live
- [ ] Returns pull request and this deployment pull request reviewed and merged into `main` by Mwita.
- [ ] Neon database created; Render services created from `render.yaml`; backend readiness is `UP`. (not yet done)
- [ ] Owner password is long, used nowhere else and stored in a password manager. (not yet done)
- [ ] `FPA_STAFF_MFA_KEY` is set in Render and a copy is in the password manager; the backend starts. (not yet done)
- [ ] The Owner signs in straight after setup, links an authenticator app and saves the ten recovery codes offline. (not yet done)
- [ ] Each staff member signs in once, links an authenticator app and can then sign in with a code. (not yet done)
- [ ] Lost phone rehearsed: the Owner resets one test staff member's authenticator and that person enrols again; one Owner recovery code was used once and refused a second time. (not yet done)
- [ ] A test customer resets a forgotten password with a code from **Customer help**. (not yet done)
- [ ] A backup was taken with `scripts/backup-db.ps1` and **restored once into a scratch database**. (not yet done)
- [ ] Products, categories, prices and stock added through the staff pages (production starts empty). (not yet done)
- [ ] Re-read Render's and Neon's current free-tier terms; confirm no card or paid plan was needed.

## Full flow on the live site (one test order, then clean up)
- [ ] Customer registers, signs in, adds an item to the cart, sees the quote, submits an order.
- [ ] Sales staff see the order notice, confirm it with a delivery fee and note.
- [ ] Payment recorded and receipt shown; stock reserved, then consumed on delivery or collection.
- [ ] Delivery staff move the order forward (ready, out for delivery, delivered).
- [ ] A return is recorded on the delivered order: resellable stock goes back on hand, the balance shows a refund due, and the customer sees the notice.
- [ ] A reject and a cancel each tell the customer the reason.
- [ ] Staff roles: Inventory and Delivery cannot reach order or finance pages (expect 403).
- [ ] A staff account that has not set up its authenticator can only reach the set-up screen (everything else is 403).
- [ ] Sign-out works; the session cookie is `Secure`, and signing in on a second browser works.

## Security spot checks
- [ ] `/actuator/env`, `/actuator/beans` and similar return 401. Only the health endpoints are public.
- [ ] Login throttling: ten wrong passwords for one test account block that account for up to 15 minutes, while another customer on a different network can still sign in (see step 5 of `docs/deployment.md`).
- [ ] No secrets in the repository: `git grep -i password` shows only test and example values.
- [ ] Error pages show no stack traces.

## First week
- [ ] Check the site each morning; note any cold-start complaints.
- [ ] Weekly backup, copied off the PC.
- [ ] Decide whether to move to always-on paid plans (needs the Owner's explicit approval).
