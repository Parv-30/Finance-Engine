# Evaluation of the interest suggestions (RFC 0008)

Written by `scripts/evaluate-interests.ps1` on 2027-01-01; do not edit by hand. All data is made up. The application's own learning, ranking, storage and graph sync are measured; the companies, funds, fund ranking and time are stand-ins.

Machine: Windows 11, 20 logical processors, 17 GB of memory, Java 21.0.8, PostgreSQL 17.4, Neo4j 5.26.35.

## 1. Learning (simulated)

200 simulated owners over 200 made-up companies, each with one topic or, for two in five, two of the 22 topics. An owner likes any company with one of three hidden topics, hints at one of the three, then acts on a company picked evenly from those shown, at most ten: a liked one is saved or opened (half each), another is dismissed, and one judgement in five is the wrong way round. 5 actions make a day.

Precision@10 is the liked companies among the ten places, out of ten: an empty place is a miss. Mean over the owners. All three lists leave out the same saved and dismissed companies. "Hint only" ranks by the hint and learns nothing; "random" is the expected value of ten picked at random. Saved and dismissed companies leave the lists, so fewer liked ones remain to be found as actions go on: compare the columns of a row rather than one row with another.

A list holds at most 3 companies of a topic, so it is often shorter than ten. The share of shown that is liked is averaged over the lists that are not empty only, so read it beside the owners shown nothing.

### Original seeds (owners 1000 to 1199, companies 42)

| Actions | Learned, precision@10 (simulated) | Hint only (simulated) | Random (simulated) |
|---|---|---|---|
| 0 | 0.31 | 0.31 | 0.18 |
| 10 | 0.35 | 0.30 | 0.16 |
| 25 | 0.37 | 0.26 | 0.15 |
| 50 | 0.37 | 0.15 | 0.13 |

| Actions | Learned: list length | Learned: share of shown liked (non-empty lists) | Hint only: list length | Hint only: share of shown liked (non-empty lists) |
|---|---|---|---|---|
| 0 | 4.38 | 0.83 | 4.38 | 0.83 |
| 10 | 7.52 | 0.54 | 4.28 | 0.83 |
| 25 | 9.65 | 0.38 | 3.53 | 0.85 |
| 50 | 9.79 | 0.38 | 1.73 | 0.90 |

| Actions | Learned: owners shown nothing | Hint only: owners shown nothing |
|---|---|---|
| 0 | 0 of 200 | 0 of 200 |
| 10 | 1 of 200 | 1 of 200 |
| 25 | 3 of 200 | 16 of 200 |
| 50 | 3 of 200 | 68 of 200 |

After 50 actions, owner by owner (simulated): learned was better than hint only for 148, the same for 52 and worse for 0; it was no better than random for 34. Actions not taken because nothing was shown: 113 of 10000.

### Held-out seeds (owners 20000 to 20199, companies 99)

| Actions | Learned, precision@10 (simulated) | Hint only (simulated) | Random (simulated) |
|---|---|---|---|
| 0 | 0.31 | 0.31 | 0.18 |
| 10 | 0.35 | 0.31 | 0.16 |
| 25 | 0.35 | 0.27 | 0.15 |
| 50 | 0.36 | 0.16 | 0.14 |

| Actions | Learned: list length | Learned: share of shown liked (non-empty lists) | Hint only: list length | Hint only: share of shown liked (non-empty lists) |
|---|---|---|---|---|
| 0 | 4.65 | 0.80 | 4.65 | 0.80 |
| 10 | 7.81 | 0.52 | 4.62 | 0.80 |
| 25 | 9.51 | 0.36 | 3.96 | 0.81 |
| 50 | 9.70 | 0.37 | 2.22 | 0.82 |

| Actions | Learned: owners shown nothing | Hint only: owners shown nothing |
|---|---|---|
| 0 | 0 of 200 | 0 of 200 |
| 10 | 0 of 200 | 0 of 200 |
| 25 | 3 of 200 | 11 of 200 |
| 50 | 5 of 200 | 59 of 200 |

After 50 actions, owner by owner (simulated): learned was better than hint only for 137, the same for 63 and worse for 0; it was no better than random for 41. Actions not taken because nothing was shown: 120 of 10000.

### Before and after the change to dismissals

Until 2027-01-01 a dismissal was subtracted from a topic's strength, which could reach zero; now it only scales the strength down (RFC 0008, section 3). Each cell is before / now, with the same simulated owners and companies. "Hint only" changes too, as it leaves out what the learning run saved and dismissed.

The "before" figures were recorded from an earlier run of the old rule on 2027-01-01, are copied into the evaluation as constants and cannot be reproduced by the script, which measures only the "now" figures. The held-out "before" rows come from that same run: the evaluation, already extended with the held-out seeds, run with the ranking code as it was before the change.

| Seeds | Actions | Precision@10 | Hint only | List length | Share of shown liked (non-empty lists) | Owners shown nothing |
|---|---|---|---|---|---|---|
| Original seeds | 0 | 0.31 / 0.31 | 0.31 / 0.31 | 4.38 / 4.38 | 0.83 / 0.83 | 0 / 0 |
| Original seeds | 10 | 0.32 / 0.35 | 0.31 / 0.30 | 6.04 / 7.52 | 0.63 / 0.54 | 16 / 1 |
| Original seeds | 25 | 0.27 / 0.37 | 0.22 / 0.26 | 5.95 / 9.65 | 0.50 / 0.38 | 49 / 3 |
| Original seeds | 50 | 0.18 / 0.37 | 0.10 / 0.15 | 3.84 / 9.79 | 0.52 / 0.38 | 107 / 3 |
| Held-out seeds | 0 | 0.31 / 0.31 | 0.31 / 0.31 | 4.65 / 4.65 | 0.80 / 0.80 | 0 / 0 |
| Held-out seeds | 10 | 0.32 / 0.35 | 0.31 / 0.31 | 6.36 / 7.81 | 0.62 / 0.52 | 9 / 0 |
| Held-out seeds | 25 | 0.29 / 0.35 | 0.24 / 0.27 | 6.36 / 9.51 | 0.51 / 0.36 | 37 / 3 |
| Held-out seeds | 50 | 0.21 / 0.36 | 0.11 / 0.16 | 4.49 / 9.70 | 0.52 / 0.37 | 94 / 5 |

## 2. Agreement of the Neo4j and Java paths

500 generated graphs (seed 7), each of 1 to 60 made-up companies, 0 to 60 made-up funds and 0 to 6 topics of interest, each written to Neo4j and searched both ways. Paths are compared with their links' bases, order aside.

| Measure | Result |
|---|---|
| Graphs | 500 |
| Items in them, summed | 30039 |
| Paths compared, summed | 10872 (3179 through a related topic) |
| Graphs that differ (target 0) | 0 |

## 3. Recovery (Neo4j killed and its graph deleted)

5 times: the server's processes are killed, 10 actions are taken while it is down, the graph's files are deleted and the server is started again, with the application's own sync loop running. Made-up data (seed 11): 200 companies and 100 funds. Time runs from the start command until suggestions come from the graph again.

| Run | Server accepts connections (s) | Graph used again (s) | Activity rows lost (target 0) | Lists as before |
|---|---|---|---|---|
| 1 | 8.9 | 31.4 | 0 of 13 | yes |
| 2 | 8.4 | 26.2 | 0 of 23 | yes |
| 3 | 8.5 | 20.8 | 0 of 33 | yes |
| 4 | 8.7 | 15.2 | 0 of 43 | yes |
| 5 | 8.1 | 40.3 | 0 of 53 | yes |

Median time to use the graph again: 26.2 s; longest: 40.3 s. This includes the server's own start and the application's wait of up to 30 s after a failed attempt and 5 s between turns. Suggestions kept coming from the Java paths meanwhile. "Lists as before" compares the company and fund suggestions from the graph with those from Java while the server was down.

## 4. Speed with 5,000 items

2500 made-up companies and 2500 made-up funds (seed 13), a hint of 5 topics and 140 actions. Times are of the whole call in one process with PostgreSQL and Neo4j on the same machine, one call at a time, 200 calls after 30 to warm up. Companies, funds and fund ranking come from memory, so reading them is not in these times.

| Suggestions | Paths from | Median (ms) | p95 (ms) | Longest (ms) |
|---|---|---|---|---|
| Companies | Neo4j | 370.8 | 437.4 | 561.6 |
| Funds | Neo4j | 371.6 | 438.5 | 497.8 |
| Companies | Java | 101.4 | 142.6 | 181.6 |
| Funds | Java | 122.9 | 176.3 | 188.4 |

| Graph work | Times | Median (ms) | p95 (ms) | Longest (ms) |
|---|---|---|---|---|
| Rebuild: build the content, delete and write all | 10 | 2326.8 | 3403.2 | 3403.2 |
| Drift check: build the content, read the graph back | 10 | 218.4 | 366.3 | 366.3 |

The drift checks all finished within the application's 5 s read limit.

## Limits

- The learning figures are simulated. The simulated owner's taste is made of the same topics the ranker uses, and companies are tagged without error, so they show that learning works as designed, not that a real person would like the list.
- The behaviour of the owner (three tastes, even choice among those shown, one wrong judgement in five) is assumed. Other assumptions give other figures.
- Learning was simulated on companies only, with 200 of them. The app holds far fewer today, and with few companies the lists are much shorter.
- The shortlist signal and decay over long gaps are not simulated.
- At 10 actions learning is barely ahead of the hint alone: 0.35 against 0.30 (original seeds), 0.35 against 0.31 (held-out seeds).
- The change to dismissals has a cost: after actions, a smaller share of what is shown is liked than before (see the comparison above). A topic liked once by mistake now stays at a low share instead of being wiped out. And where only one topic has a strength, dismissals no longer lower its companies' match; only the dismissed ones are hidden.
- The low precision@10 at the start comes mostly from short lists, not wrong ones: the limit of 3 per topic leaves places empty, and an empty place is a miss.
- The simulated owner never sets a new hint or undoes a dismissal, so a list that empties stays empty to the end of the run.
- Neo4j is slower than Java here: a median of 370.8 ms against 101.4 ms for a company list.
- Agreement covers generated links among the topics of one topic file.
- Recovery and speed were measured on one machine, with whatever else it was doing. They are not a load test: one user, one call at a time.
