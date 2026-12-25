===============================================
Features and ides to make Aurora TMS better
===============================================
Home screen
-----

Cosmetic stuff
-------------

Tournament list
------------------
Remove unnecessary information from tournament info now that full tournament config is used for entry

Tournament Entry signup
----------------
done ? - Change add option for dropping the membership option in case they are withdrawing completely.

When user chooses 'My membership is current', ask add information about the other tournament where they paid or
paid directly to USATT.  E.g. name of tournament & date and which option they chose to pay.

Improve performance of event Enter or Drop by returning all new statuses from that call, instead of issuing another call to get
the status.

Change pricing algorithm to not charge player anything if they only enter waiting list.  Just confirm entries.  But if
they enter at least one even then add all fees and make them pay.

Withdrawals
-----------
Make registration fees refunds optional or perhaps set amount that is kept.
Configured in tournament config screen.

Payment & refund dialog
------------------
Handle error during refund and don't confirm changes that led to a refund.

Change status labels for successful payment refund to 'Paid' and 'Refunded'.

Stripe account onboarding
------------------
Maybe add information about the cost of using the platform when Tournament Directors are configuring the account.
Say about 2.9% + 30 cents and %1 application fee.  Say what happens during refunds no refund for Strip fee, but refund of application fee of 1%.

Stripe connect on-boarding start page - figure out why the Stripe button is now smaller.

Don't allow creation of a tournament unless TD was onboarded to Stripe or at least don't allow them to make the tournament
visible to players (In setup vs running)

Account page
----------------
Show status (connected or not)
Show balance in account ?

User onboarding
----------------
Allow user to enter USATT membership id during onboarding for users who paid on USATT website before their first match.

Profile screen
----------------


Tournament Director dashboard
--------------------------------
Have multiple panels which lead to more detailed screens.
1) panel with players who signed up letting you inspect all entries
2) panel with waiting list - brief but leading to one with full control
3) panel with financials - total collected, total unsold spots, deduct stripe and application fees.  potential revenue after paying USATT and platform.
4) panel with statistics - %full, number of players, maybe sort by state/country.  How quickly it filled compared with prior year tournaments.

Collect information about who is on the waiting list to let TD assign free spots to these people - manual management
Allow swapping events one for another as they wished.
Allow adding some notes (like he really wants this event instead of that other one).  Or maybe color code 'interest' 'give up' events.
Show contact information and allow sending email about it. Ideally SMS in the future.
Give option to specify how much time they need to pay.  Set the pending-confirmation date that much time into the
future to avoid being erased by cleanup process.

Draws
----------------------
done - Allow adding or replacing a player to event after draws are made i.e. during a tournament. Slot the new player into the empty spot.
Prevent clearing/generating draws when match scores are already entered.
Allow changing single elimination draws via drag and drop
nice to have.  Maybe even have special requests from players in the form (I don't want to play against X because he is from my club)

Play time scheduling
-----------------------------------
Allow to fit the regenerated match cards into schedule without the need to redo whole schedule.  Find out the tables and groups and try to
reuse table assignments if possible or just use the range of tables for both RR and SE rounds.

Allow swapping tables, perhaps via 'Enable table swapping' vs 'Push around when dragging', since Gridster2 library can work
only in one mode or the other but not both.  This is for giant round robin table scheduling which uses the entire time and all tables
leaving no room to move things around.

Show players on the match card when hovering over a match card tile. A small table with letter code, rating, last & first name.

Match Score Entry
--------------------
Fix issues allowing entry of invalid or incomplete scores via dialog
Don't indicate winner until the second score is entered for the last game.
Don't show this player place.

Add ability to disable/enable phone score entry per event.

Audit
-------

Unpaid entries cleanup process
---------------------------
On Membership verification screen allow filtering down to those who didn't pay / or paid unnecessarily and allow
to send them emails asking them to pay / get refund.

Referee dashboard
-----------------------
Show which events are completed, in progress

Show table usage
-----------------
Allow assigning umpires to table for umpiring by drag and drop.
Maybe show which matches they umpired today to see if the umpire is overworked or maxed out events.

Table usage
------
Check if table is assigned before attempting to print match score sheet.  I think this was buggy.
Add filtering by event so it is easy to find the status of event match readiness.

Support for doubles
---------------------
Show paired doubles partners in the player list.  Right now there is no room.

Tournament Config
--------------------
Fix total count of entries in tournament by adding up event max entries on the event list screen.

Player Today screen
----------------------
Add 'Call Tournament Director' to the 'Check-In, communicate' screen.
Use label 'Check in' for daily.  'Event Check-in' for events.  Maybe use a toggle switch for quick check in for event.
Maybe call it a Status instead of Check in.

Club affiliation
----------------
Implement these steps listed here: https://www.teamusa.org/usa-table-tennis/clubs/club-application
Club Affiliation Steps

    Identify a club administrator
    Club administrator must be SafeSport Compliant

    Log in or create a USATT Account to become SafeSport Compliant
    Complete and pass a USATT Background Check
    Complete the SafeSport Training Certification

    Club administrator submits a declaration of SafeSport Compliance

    Club administrator submits club affiliation form
    -- created list of affiliation forms.  Can add/delete/clone.
    -- created editor for affiliation forms.
left to do: implement various statuses.  Notes for approve/reject.
Disallow saving once the application is submitted until it is rejected or approved.
Only allow USATT official to approve/reject
Only allow Club administrator to create/submit/pay
Send email to Tina Ray when new application is submitted.
Send email when applicaiton is approved or rejected to club administrator
nice to have: add club pictures/logo - need to implement image file repository.

    Pays $75.00 annual club affiliation fee
remaining: Create USATT account in Stripe.  Maybe by onboarding a USATT official.
Hookup payment dialog to USATT account and possibly refund dialog as well.

    Club updated to USATT website - i.e. copy relevant data to the club table
    Club administrator submits certificate insurance request form
    USATT issues an insurance certificate

Match officials Management
--------------------------
Generate random password during profile creation and send email to the user to reset it on the first login.  Maybe force users to
go to reset screen when they are in this state.

Images Repository
----------------
Add ability to take pictures and upload them directly from the phone camera or from computer's disk.
This could be used to upload pictures of the venue during sanction application, player picture in the profile, backgrounds for live scoring
Perhaps advertising images shown on home screen about the upcoming tournaments / store specials in a carousel for rotating images.
This service would need to scale the pictures to several sizes appropriate for small phone screen and large PC screen.
The tournament could then share pictures of the venue.

Live score entry
----------------
Get the prototype to work and polish the screens.
Use images repository for customizing background for large/TV displays.

Support of other types of events
-----------------------
Add support for team tournaments
Add support for leagues and clinics.

Bugs
----------------
Use more restrictive query in Find by Name dialog to get more hits easily

select first_name, last_name, te.eligibility_rating, te.seed_rating, te.id
from usattplayerrecord ur, tournamententry te, userprofileext up
where ur.membership_id = up.membership_id and up.profile_id = te.profile_id
and first_name in ('Anelia') and te.tournament_fk = 895;


Fix screen size in draws so last group can be seen

Event entry for Jeffrey Jiao was in the pending state.
Earlier entry went through but it allowed creation of another entry? How?

Fix issue with discard - it may be related to this.

Log names of players whose entry is deleted if not too expensive

Add logs for entry creation, payment confirmation, discarding.

Resend the activation email for those who didn't get it

Fix audit to show the name of data entry clerk. instead of N/A.

Fix withdrawing from the tournament after visiting View Entry screen - Lyubomyr L. case where he received email about withdrawal.

Fix membership option back to membership current when player withdraws.

Skip players who didn't have any entries when playing or perhaps didn't even participate in the tournament.


Checkin screen
Fix issue where data entry clerk marks the player as checked in and he is not shown as checked in.  Only players check in is shown.
Filter out those who checked to show only those who didn't with simple button or toggle
Make the estimated time of arrival a required field or display the field as not null.


Score entry screen
Disable Save button when the whole match is not entered.
maybe - Change Save to Finish button

Matches list
Split the list between Remaining and Completed
Show warning on default if they didn't enter any scores yet not just when they entered them

Indicate in rankings screen and in other places who is unrated and assign 1, 2 & 3rd place accordingly on Prizes screen.

2024 Aurora Summer Open improvements
-------------------------------------
Show confirmed advancing players in single elimination phase or TBD instead of top seed from the feeding group.

Add a filter to show only matches ready to be played instead of all matches.

still not done - Fix issue with my results page clipping the bottom of the screen. (add some large margin)?

Allow tournament director to modify player entry even during the tournament to allow for resolving any payment issues.

- Schedule screen enhancements
Maybe use TBD instead of player names.
Maybe collapse other days so it is easy to find current day matches.
Don't create a match card for 3rd and 4th place when there are only 3 groups

- Check in screen
left alone for now - Move Cancel and Save buttons to the bottom of since users expect to scroll down.

- Draws screen
Still clipping the bottom most group

- Results screen
The screen is not showing doubles event or 1650 event results in 2024 Illinois State Championship.
There is 'TournamentResultsController  : Illegal Capacity: -1' exception.
Maybe it has to do with only 3 groups of 4 players and not playing 3rd and 4th place match?
Has rendering problems for single elimination phase

- Prizes screen is not showing doubles winners past 1st and 2nd.

- Data Entry Score entry dialog -
Audit entries not showing for some reason

- Phone score entry screen
Use larger font to prevent flipped score entry?
Prevent moving to the next/previous screen when the result is incorrect e.g. 10:4

Payments bug -

Monitor screen can't retrieve the large purple background image.

Create ReadWriteMany volume based on NFS which can be configured as a truly shared drive.


-------------------------------------
2026 USATT Midwest Championship - improvements
Highlight players advancing from the RR round both in Draw generation phase and on player view of draws

Disable SE draw changes if the match score was entered already.

Playes who creaed their profile with all lower case in first and last name are not shown on the list of entries.

Add more space on score entry dialog below buttons

Update membership options to Bronze, Silver, Gold etc.

Allow umpire score entry for a match through phone not the real time score entry system.

Add column on umpire management screen with total number of matches

On schedule for player indicate matches that are provisional so they don't confuse them with matches that have been confirmed.

Add the ability to email schedule and group players to players who can't access the app.  Add it on checkin screen.

Ability to merge accounts easily.

Show new player status conflicts e.g. blue icon. or new screen showing who is where.
Add ability to call other player using phone icon.

fix Results screen to show RR and SE round matches.
Remove bolded font.

fix the Prizes screen where Igor F. was showing both in 1st and 3rd place.
figure out why all events are showing as giantRR = true;

"eventName": "Under 2500 RR",
    "resultsAvailable": true,
    "firstPlacePlayer": "Keller, Ethan",
    "secondPlacePlayer": "Batkhuyag, Amina",
    "thirdPlacePlayer": "Keller, Ethan",
    "fourthPlacePlayer": "Batkhuyag, Amina",

        "eventId": 369,
        "eventName": "Women's Singles RR",
        "resultsAvailable": true,
        "firstPlacePlayer": "Joseph, Isabella",
        "secondPlacePlayer": "Kasymova, Aruuke",
        "thirdPlacePlayer": "Kasymova, Aruuke",
        "fourthPlacePlayer": "Joseph, Isabella",
        "play3rd4thPlace": false,

        {
            "eventId": 366,
            "eventName": "Men's Singles RR",
            "resultsAvailable": true,
            "firstPlacePlayer": "Falchuk, Igor",
            "secondPlacePlayer": "Yao, Marcus",
            "thirdPlacePlayer": "Falchuk, Igor",
            "fourthPlacePlayer": "Yao, Marcus",
            "play3rd4thPlace": false,
            "giantRREvent": true
          }
Only this one was really giantRR = true; in a group of 3.  But I couldn't switch it to be RR.
Maybe what is needed is just count the rounds. If one then really RR.
    "eventId": 378,
    "eventName": "Women's Over 40 RR",
    "resultsAvailable": false,
    "firstPlacePlayer": null,
    "secondPlacePlayer": null,
    "thirdPlacePlayer": null,
    "fourthPlacePlayer": null,
    "play3rd4thPlace": false,
    "giantRREvent": true
  }
Matches screen use blue dot instead of bold font to indicate your matches.
Divide matches into To Be Played and Completed.

Fix issue on score entry screen where they want to correct prior game score and are unable.

Prevent users from creating two accounts with the same email address or membership id.
Redirect them to RESET password screen if they try to create an account with an email address that is already in use.

Figure out what is causing matches appear to at 8:00 am on the schedule.
Is it because of the move matches or force matches via table management?

Correct all accounts with fake emails.

Figure out why imported entries from omnipong are using firstname.lastname@gmail.com as email address instead of the one in the .csv file.

When creating a new event add option for a Giant Round Robin type of draw.

Display enhanced schedule which shows gaps between matches so you can slot the SE matches into the gaps.\







# 2026 Aurora Fall Open Feedback

## Score entry and match warmup

- Indicate who serves in each game on the score entry screen.
- Change the match card's **Enter Score** button to **Start Match**. This opens a screen where players choose who serves first; save that choice in the existing match object.
- After server selection, show a two-minute warmup timer. Enable **Continue** when the timer finishes, then open the existing match score entry screen. This helps players stay within the allowed warmup time and avoid delays.
- On the score entry screen, show the current server with a small ball indicator at the end of the line containing the player's name or doubles team.
- Recalculate and update the server indicator as users navigate between games.
- If a user leaves score entry with **Save** after completing warmup, replace **Start Match** on the match card with **Enter Score**. That button should open match score entry directly so the user can enter the remaining game scores without repeating server selection or warmup.
## Match card defaulting

- Remove the default checkboxes so users do not tap them instead of the **Default** button below. Leave the **Def** column blank initially. After a player is defaulted, show a **Def** column with a checkmark for that player instead of a checkbox.

## Match results visibility

- Show results for all matches so players can see how others, including their opponents, performed in other matches. This helps players understand unexpected wins and whether a player may have beaten stronger opponents and could receive a rating increase.
- Consider providing access from both places: on **Draws**, show match card details including each match score; from **My Results**, let players open the matches of their opponents, selected from all matches.
- On **My Results**, give each listed match a right-side arrow or make the opponent's name a link. Open an opponent detail screen showing their name and all their matches in the same list style as **My Results**, without links to drill down to their opponents. The Back button returns to **My Results**.

## Match card TBD opponents

- On match cards for later rounds, show **TBD** when a player's opponent has not been determined yet. Currently, that opponent's spot appears blank.

## Scheduler screen table reassignment

- Investigate whether Gridster can reduce automatic movement and pushing of other match rectangles when a user moves a selected match across many matches. The current behavior can scatter other matches to make room, making the Scheduler screen sensitive for novice users and causing unintended table reassignments.

- Preserve each match's original table assignment separately from `assignedTables`. Populate `originalAssignedTables` only when matches are moved on the Scheduler screen or their schedule is generated automatically. Changes made later through **Manage Tables** update `assignedTables` while leaving the original assignment intact, so the Scheduler screen can display the scheduled assignments instead of placing matches in 8 am time slots.

## Table Management match scores

- Add a **View Scores** button to the toolbar on the Table Management screen. It should open a popup listing matches and completion status for the match cards selected in the center of the screen, without switching to the match score entry screen. Show each match in a condensed format, with player names separated by the score.
- Highlight matches that are behind schedule and need priority, using a red or orange indicator and showing how late each match is. Also show whether its players are available by checking current matches to see if they are playing elsewhere.
