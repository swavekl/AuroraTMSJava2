# Chapter 7 — Round Robin Competition

## 1. General

Round robin (RR) competition is a favorite of tournament players because it enables players of all levels to play several matches regardless of whether they win or lose.

## 2. Format

The format for a tournament, and events within the tournament, must be made early in the planning.

* **2.a. Planning Factors:**
  * **2.a.1.** Time and tables available.
  * **2.a.2.** Number of entries expected.
  * **2.a.3.** Number and format of other events (do not schedule anyone in two RR events simultaneously).
  * **2.a.4.** Age and playing level. Juniors/novices play maximum matches; Seniors (40+) and high-rated players (>2000) should not play more than 7–9 demanding matches per day.
* **2.b.** Preliminary RR normally leads to advance RR or elimination stages.
* **2.c. Carry-over results:** TD must determine before play whether preliminary head-to-head results carry over to final groups.

## 3. Event Scheduling

* **3.a.** Allow time for match play and calculations between phases.
* **3.b.** Schedule highest-rated events first, followed by lower classes.
* **3.d.** Matches normally best of 5 games (11 points).

## 4. Group Size

* **4.a.** An even number of players requires one less round than player count; odd number requires rounds equal to player count.
* **4.b.** Groups must contain **at least 4 players**. Groups of 3 risk turning into single elimination if a default occurs.

## 5. Unrated Players

* **5.b.** Unrated players may compete in rating-limited events but can be restricted from advancing if specified on entry blank (*"Unrated players may enter round robin rating events but will not be permitted to advance from the group. The rated player with the highest finish will advance."*).
* **5.c.** Unrated players **must** be allowed to advance in Giant Round Robin events, age-limited, or open/championship events.

## 6. Giant Round Robin

All players enter preliminary groups of 5+ players and are placed into Championship and Class events based on their finishing position.

### Example Options for Multiple Round Robin Competition

| Option | Players | Prelim Groups | Players / Group | Prelim Matches | Event Groups | Matches / Group | Playoff Matches | Total Matches |
| ----- | ----- | ----- | ----- | ----- | ----- | ----- | ----- | ----- |
| **1** | 72 | 12 | 6 | 180 | 18 | 4 | 18 | 306 |
| **2** | 60 | 10 | 6 | 150 | 12 | 5 | 18 | 288 |
| **3** | 48 | 8 | 6 | 120 | 12 | 4 | 18 | 210 |
| **4** | 40 | 8 | 5 | 80 | 10 | 4 | 15 | 155 |
| **5** | 36 | 6 | 6 | 90 | 6 | 6 | 0 | 180 |
| **6** | 32 | 8 | 4 | 48 | 8 | 4 | 12 | 108 |

## 7. Extra Tables

Assign extra tables to larger groups (e.g., groups of 5 vs 4) to ensure all groups finish around the same time.

## 8. Match Scheduling & Sequences

Matches must follow a fixed rotation to ensure the final, decisive match occurs in the last round.

* **1 Player to advance:** Highest seeds (A vs B) play in the **last** round.
* **2 Players to advance:** B vs C play in the **last** round.

### Match Sequence Formulas (Round-by-Round)

To generate match schedules for an even number of players $N$, place player letter $A$ fixed at top left, and rotate remaining letters counter-clockwise:

```
Round 1:   A vs D | B vs C
Round 2:   A vs C | D vs B
Round 3:   A vs B | C vs D
```

### Standard Match Sequences Table

```mermaid
graph TD
    subgraph 4-Player Group (1 Advances)
        Direction1["Round 1: A-C, B-D<br/>Round 2: A-D, B-C<br/>Round 3: A-B (Final), C-D"]
    end
    subgraph 4-Player Group (2 Advance)
        Direction2["Round 1: A-C, B-D<br/>Round 2: A-B, C-D<br/>Round 3: A-D, B-C (Decisive 2nd Place)"]
    end
```

## 9. Draw Procedures & Snake System

* **9.b. Seeding:** Seed #1 player to Group A, #2 to Group B, etc.
* **9.c. Snake System:** Arranging players by rating left-to-right, then right-to-left to balance groups equally:

$$\begin{array}{cccccccc}
\text{Group A} & \text{Group B} & \text{Group C} & \text{Group D} & \text{Group E} & \text{Group F} & \text{Group G} & \text{Group H} \\
\hline
1 & 2 & 3 & 4 & 5 & 6 & 7 & 8 \\
16 & 15 & 14 & 13 & 12 & 11 & 10 & 9 \\
17 & 18 & 19 & 20 & 21 & 22 & 23 & 24 \\
32 & 31 & 30 & 29 & 28 & 27 & 26 & 25
\end{array}$$

## 10. Draw for Single Elimination Following Round Robin Play

* **10.b.** Group winners advance to single elimination. Winner of Group A goes to line 1; Group B to bottom line; Groups C/D drawn to middle lines.
* **10.c. Two advancing per group:** Winner and Runner-up from the same RR group are placed in opposite halves of the elimination bracket.

## 15. Tie Breaking Procedures

Ranking within a group is determined by **Match Points**:
* **2 Match Points:** Win
* **1 Match Point:** Loss in a played match
* **0 Match Points:** Loss in an unplayed/unfinished match (default)

### Multi-Way Tie Breaking Algorithm

```mermaid
flowchart TD
    Start[Tie Between 2 or More Players] --> Step1{Is it a 2-Way Tie?}
    
    Step1 -- Yes --> HeadToHead[Winner of Head-to-Head Match Advances]
    
    Step1 -- No (3+ Players Tied) --> SubMatch[Calculate Match Point Ratio ONLY among tied players]
    
    SubMatch --> CheckMatch{Does Match Ratio break tie?}
    CheckMatch -- Resolved --> Complete[Assign Places]
    CheckMatch -- Partial/Unresolved --> SubGames[Calculate Game Ratio (Games Won / Games Lost) ONLY among tied players]
    
    SubGames --> CheckGames{Does Game Ratio break tie?}
    CheckGames -- Resolved --> Complete
    CheckGames -- Partial/Unresolved --> SubPoints[Calculate Point Ratio (Points Won / Points Lost) ONLY among tied players]
    
    SubPoints --> CheckPoints{Does Point Ratio break tie?}
    CheckPoints -- Resolved --> Complete
    CheckPoints -- Unresolved --> CoinToss[Determine Remaining Places by Lot / Coin Toss]

    classDef default fill:#f9f9f9,stroke:#333,stroke-width:1px;
```

> **Important Rule (15.b.3):** At any calculation stage (Matches, Games, Points), if a position is clearly determined, that player is assigned their place and **excluded from further tie-break calculations**. The tie-break process then restarts from the head-to-head / match point stage for the remaining tied players.