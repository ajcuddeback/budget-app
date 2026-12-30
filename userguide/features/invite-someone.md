# Invite someone to your household

Add a partner, a family member or anyone else you share money with. You create an invitation
link and send it to them yourself — in a message, or by reading it out. Nightjar Budget does not send
any email.

## Before you start

- You need to be an **owner** of the household. If you do not see an **Invite someone** button in
  **Settings → Household**, you are not an owner — see [What the roles mean](manage-members.md#what-the-three-roles-mean).
- Decide what role they should have. **Owner**, **Member** or **Viewer** are explained in step 4.

**Two things to understand before you send anything.**

**The invitation link is like a password.** Anyone who has the link can join your household —
whoever it was meant for, and anyone it is forwarded or shown to. Send it only to the person you
mean, by a channel you trust, and do not post it anywhere other people can read. If you think it
has reached the wrong person, revoke it (see below) and make a new one.

**Whoever runs the server can see everything your household records.** Every transaction, every
balance, every note is visible to the person who runs this instance. Nightjar Budget does not hide
your data from them — and neither does it hide it from anyone else in the household. The person you
invite is told this on the invitation screen, before they join. It is fair to tell them yourself
as well, especially if you are not the person who runs the server.

## Steps

1. Select **Settings** in the menu on the left, then select the **Household** tab.

2. Select **Invite someone**, at the top beside **Settings**.

   A window called **Invite someone** opens.

   ![Settings → Household, with the Invite someone button at the top circled.](../images/invite-someone--household.png)

   ![The Invite someone window with an empty email box and three role choices: Owner, Member and Viewer.](../images/invite-someone--invite-form.png)

3. Enter their email address in **Their email address**.

   Enter the address they will sign in with. If they do not already have an account on your
   server, their new account is created with this address — so type it carefully. If they already
   have an account, use the address of that account.

   The link, not the address, is what lets them in. The address decides who they become.

4. Choose their role under **Their role**.

   - **Owner** — everything, including inviting and removing people.
   - **Member** — can see and change the household's money.
   - **Viewer** — can see the household's money, but not change it.

   **Member** is chosen to begin with. You can change someone's role later in **Settings → Household**.

5. Select **Create link**.

   ![The Invite someone window with an email address entered, Viewer chosen, and the Create link button circled.](../images/invite-someone--invite-filled.png)

   The window changes to show the link in a box labelled **Invitation link**, with a warning
   underneath it.

   ![The invitation link, with the warning "Treat this link like a password" outlined beneath it.](../images/invite-someone--invite-link.png)

6. Select **Copy link**.

   **Link copied.** appears beside the button, and the link is ready to paste into a message.
   **This is the only time Nightjar Budget shows it.** If you close the window without copying it, you
   will need to make a new one.

   ![The Copy link button circled, with "Link copied." beside it.](../images/invite-someone--invite-copied.png)

7. Send the link to them.

8. Select **Done**.

   The window closes.

## What you'll see

Under the link, Nightjar Budget repeats the warning: **Treat this link like a password: anyone who has
it can join this household as** the role you chose. **It works once and expires** on the date it
shows. After one person has used it, or after that date, it stops working.

Once they accept, they appear under **People** in **Settings → Household** with the role
you chose. See [Join a household](join-a-household.md) for what they will go through.

## Cancel a link you have already made

If you have not closed the window yet, select **Revoke link**. You'll see **This link has been
revoked and can no longer be used.** Anyone who tries it from then on is told it cannot be used.

![The Invite someone window after revoking: "This link has been revoked and can no longer be used."](../images/invite-someone--invite-revoked.png)

To make another one, select **Invite another person**.

## Things that can go wrong

**Something went wrong on our side, with a reference code.**
The link was not created. Try again. If it keeps happening, give the reference code to the
person who runs your server.

**They say the link does not work.**
It has probably expired, been used already, or been cancelled. Nightjar Budget shows the same message
for all three, on purpose. Make them a new one.

**I closed the window before copying the link.**
There is no way to see it again, and no list of links you have made. Make a new one. The old link
cannot be used by anyone who does not have it, and it stops working on the date that was shown
under it.

## Related

- [Join a household](join-a-household.md) — what the person you invite sees
- [What the roles mean, and managing members](manage-members.md)
