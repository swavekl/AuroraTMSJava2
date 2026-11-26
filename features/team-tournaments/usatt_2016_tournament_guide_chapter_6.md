# Chapter 6 — Draw Procedures, Elimination Events

## 1. General

The draw is one of the most important elements of a successful tournament. The two principles of the draw are to systematically select and separate seeded players and to separate, as far as is possible, players from the same home town. Nothing is more discouraging to a player than to drive 200 miles or farther, to play his neighbor in the first round of a tournament event.

## 2. Preparation

Prior to the draw, the tournament director will prepare the following:

* **2.a.** An entry list with USATT membership number, name, rating, city/state. The rating list provided by the USATT ratings chairman may be used, with unrated players added in alphabetical order at the end of the list. The list should also include the events the player has entered. Underline or highlight players entered.
* **2.b.** A separate copy of entries for each event, with the above information listed by city/state and arranged in rating sequence from high to low. The player's USATT number is needed on draw sheets only if two or more players have the same last name. The entry list should include the USATT number for all players, if they are members.
* **2.c.** Draw sheets for each event, with byes placed based on the number of entries.
* **2.d.** Computers are now available to most tournament committees. They are very useful in preparing and organizing the entry list, alphabetically, by rating, by event, by city or club. Computer draws must comply with the procedures described in this chapter.
* **2.e.** It is customary to conduct draws in order, from the highest event (Championship) to lowest (Novice). This procedure provides minimum impact if changes are necessary to avoid players meeting more than once in the first round of different events.

## 3. Computer Programs

* **3.b.** The referee is responsible for the draw and must ensure that any draw done by a computer complies with the appropriate procedures, including geographical separation.
* **3.c.** When selecting a tournament computer program, you must ensure that the computer draw can be changed by the referee to conform to draw procedures specified in this chapter.

## 4. Seeding

Seeding for open tournaments with players from associations other than USATT or Canada will be based on the latest ITTF Ranking list. For most US tournaments including only US and Canadian players, seeding will be based on the latest USATT rating list (unless otherwise notified in the entry blank). Unrated players of known (estimated) ability may be seeded, if necessary to provide a fair draw.

* **4.a.** Seeding must be done using the latest rating list provided by the Ratings chairman or from the Web.
* **4.b.** ITTF Regulations permit seeding as many players as there are in the first round of the draw (excluding preliminary rounds).
* **4.c.** Where prize money is awarded, players should be seeded to the round before the money awards, e.g. if there is prize money to semi-finalists, then you should seed at least 8 players (to the quarter finals). If there is prize money to the round of 8, then seed at least 16.
* **4.d.** In double elimination, seeding is not required. If you do seed, seeding two players is recommended.
* **4.e.** In progressive elimination use seeding procedures as for single elimination.

## 5. Geographical Separation

Geographical separation prevents players from the same area meeting in early rounds.

* **5.a.** Separation can be by club, city, state or other area. Club is the preferred separation level.
* **5.b.** Organize players by club/city/state in rating order.
* **5.c.** The #1 and #2 players from each club go in opposite halves.
* **5.d.** #3 and #4 from the same club are drawn into quarters not already occupied by players from that club.
* **5.e.** Continue the draw using the same procedures as for seeding.
* **5.f.** For larger tournaments the area for separation should be large enough to include players who normally compete against one another, e.g. cities rather than clubs.
* **5.g.** The sponsoring club normally has a very large number of entries and should get lowest consideration for separation.

## 6. Draw Sheets

* **6.a. Draft draw sheet:** Used to enter names in pencil with: last name, first name, rating, membership number, and city/area to assist in separation.
* **6.b. Official draw sheet:** Upon completion of the draw, two copies of the draw sheet will be prepared: one for the control desk and one for the wall.
* **6.c.** The last name, first name, and rating must be shown.

## 7. Draw for Single Elimination Events

The top players should be spread (seeded) throughout the draw in order to provide each section with the same number of seeded players as nearly as possible.

* **7.a.** If an event includes players from foreign associations other than Canada, association will be used in place of or in addition to city or club in preparing the draw.
* **7.b.** Random selection may be made by a coin toss, wooden dice (marked U, L, UU, UL, LL, LU), or computer-generated random numbers.
* **7.c.** The highest seed (#1) goes on the top line of the draw sheet, #2 on the bottom line.
* **7.d.** Players rated #3 & #4 highest, if from the same city as #1 or #2, are placed in the opposite half of the draw. If geographical separation is not required, they are placed by lot.
* **7.e.** Players #5 through #8 are placed in the same manner (opposite quarters).
* **7.f.** Players #9 through #16, then #17 through #32, etc. are placed using the same procedure until completed.
* **7.g.** Seeded players are entitled to 1st round byes in the order of their seeding.

### Seed Placement Diagrams (Single Elimination)

#### 8-Player Bracket Structure

```mermaid
graph LR
    subgraph Round 1
        A1["Line 1: Seed 1"]
        A2["Line 2: Bye 1 / Unseeded"]
        A3["Line 3: Seed 3/4"]
        A4["Line 4: Bye 3 / Unseeded"]
        A5["Line 5: Bye 2 / Unseeded"]
        A6["Line 6: Seed 3/4"]
        A7["Line 7: Bye 4 / Unseeded"]
        A8["Line 8: Seed 2"]
    end
    A1 & A2 --> QF1[Quarterfinal 1]
    A3 & A4 --> QF2[Quarterfinal 2]
    A5 & A6 --> QF3[Quarterfinal 3]
    A7 & A8 --> QF4[Quarterfinal 4]
    QF1 & QF2 --> SF1[Semifinal 1]
    QF3 & QF4 --> SF2[Semifinal 2]
    SF1 & SF2 --> F[Final]
```

## 8. Draw for Double Elimination Events

Except for the smaller number of players seeded, the procedures are the same as for single elimination.

* **8.a.** All matches should be best of 5 games.
* **8.b.** Priority of play should be given to matches in the losers bracket. Otherwise, when you get to later rounds, there will be a delay to catch up.
* **8.c.** When the winner of the winner's bracket plays the winner of the loser's bracket, a second match between the finalists must be played if it is the loser's first loss.

### Double Elimination Structure (8 Players)

```mermaid
graph TD
    subgraph Winners Bracket
        W_R1_1["Match 1"]
        W_R1_2["Match 2"]
        W_R1_3["Match 3"]
        W_R1_4["Match 4"]
        
        W_R1_1 & W_R1_2 --> W_SF1["Winners Semifinal 1"]
        W_R1_3 & W_R1_4 --> W_SF2["Winners Semifinal 2"]
        
        W_SF1 & W_SF2 --> W_Final["Winners Final"]
    end

    subgraph Losers Bracket
        W_R1_1 -. Loser to A .-> L_R1_1["Loser Match A"]
        W_R1_2 -. Loser to B .-> L_R1_1
        W_R1_3 -. Loser to C .-> L_R1_2["Loser Match C"]
        W_R1_4 -. Loser to D .-> L_R1_2
        
        W_SF2 -. Loser to F .-> L_R2_1["Loser Match F"]
        W_SF1 -. Loser to E .-> L_R2_2["Loser Match E"]
        
        L_R1_1 --> L_R2_1
        L_R1_2 --> L_R2_2
        
        L_R2_1 & L_R2_2 --> L_R3["Loser Semifinal"]
        
        W_Final -. Loser to G .-> L_Final["Losers Final (G)"]
        L_R3 --> L_Final
    end

    W_Final & L_Final --> Final["Grand Final"]
    Final -. If Loser Wins First Match .-> OptionalFinal["Re-Match Final"]
```

## 9. Draw for Progressive Elimination Events

Draw as for single elimination. Progression of winners and losers allows all places (1st through 8th or 16th) to be determined.

```mermaid
graph LR
    subgraph Winners Bracket
        R1_1[Match 1] --> SF1[Semifinal 1]
        R1_2[Match 2] --> SF1
        R1_3[Match 3] --> SF2[Semifinal 2]
        R1_4[Match 4] --> SF2
        SF1 --> Final[1st / 2nd Place]
        SF2 --> Final
    end
    
    subgraph 3rd-4th Playoff
        SF1 -. Loser to E .-> Playoff_3[3rd / 4th Place]
        SF2 -. Loser to F .-> Playoff_3
    end

    subgraph 5th-8th Consolation
        R1_1 -. Loser to A .-> Cons1[Consolation SF 1]
        R1_2 -. Loser to B .-> Cons1
        R1_3 -. Loser to C .-> Cons2[Consolation SF 2]
        R1_4 -. Loser to D .-> Cons2
        
        Cons1 --> Playoff_5[5th / 6th Place]
        Cons2 --> Playoff_5
        
        Cons1 -. Loser to G .-> Playoff_7[7th / 8th Place]
        Cons2 -. Loser to H .-> Playoff_7
    end
```

## 10. Draw for Combined Round Robin and Single Elimination Events

Conduct the draw based on the format for the preliminary stage, e.g. round robin or single elimination.

## 11. Handicap Competition

By using the USATT rating system, it is theoretically possible to establish a handicap based on ratings, so that players of widely different skills can play an "even" match.

* **11.a.** The forms common to the handicap event are single games to 21, 31, 41 or 51 points. Handicap events are not rated.
* **11.b.** The lower rated player starts each game with his/her score based on the assigned handicap. The serve can change after 2 or 5 points.

## 12. Alterations to the Draw

* **12.a. Before the draw is posted:**
  * **12.a.1.** Avoid players meeting in the first round of several events. If moving a player, move the lower-rated player.
  * **12.a.2. Late entries:** Accepted at discretion of TD/referee. Cannot occupy seeded lines unless seeded vacancies exist.
  * **12.a.3. Withdrawal of seeded players:** If significant balance is lost, redraw at discretion of referee.
* **12.b. After the draw is posted:** No change may be made without committee consent.
* **12.c. After play has begun:** No changes permitted except filling round robin vacancies.
* **12.d. Round Robin Vacancies (USATT domestic rule):** Permissible to move or add players to fill vacancies in round robin groups after play starts to avoid defaults.

## 13. Match Cards

Match cards must be prepared for all matches, filled out with player names, round, and match numbers. Different colors should be used for different events to speed administration.