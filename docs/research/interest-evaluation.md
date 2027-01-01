# Evaluation of the interest suggestions (RFC 0008)

Written by `scripts/evaluate-interests.ps1` on 2027-01-01; do not edit by hand. All data is made up. The application's own learning, ranking, storage and graph sync are measured; the companies, funds, fund ranking and time are stand-ins.

Machine: Windows 11, 20 logical processors, 17 GB of memory, Java 21.0.8, PostgreSQL 17.4, Neo4j 5.26.35.

## 1. Learning (simulated)

200 simulated owners (seeds 1000 to 1199) over 200 made-up companies (seed 42), each with one topic or, for two in five, two of the 22 topics. An owner likes any company with one of three hidden topics, hints at one of the three, then acts on a company picked evenly from the ten shown: a liked one is saved or opened (half each), another is dismissed, and one judgement in five is the wrong way round. 5 actions make a day.

Precision@10 is the liked companies among the ten places, out of ten: an empty place is a miss. Mean over the owners. All three lists leave out the same saved and dismissed companies. "Hint only" ranks by the hint and learns nothing; "random" is the expected value of ten picked at random.

| Actions | Learned, precision@10 (simulated) | Hint only (simulated) | Random (simulated) |
|---|---|---|---|
| 0 | 0.31 | 0.31 | 0.18 |
| 10 | 0.32 | 0.31 | 0.16 |
| 25 | 0.27 | 0.22 | 0.14 |
| 50 | 0.18 | 0.10 | 0.12 |

Saved and dismissed companies leave the lists, so fewer liked ones remain to be found as actions go on: compare the columns of a row rather than one row with another.

A list holds at most 3 companies of a topic, so it is often shorter than ten:

| Actions | Learned: list length | Learned: share of shown liked | Hint only: list length | Hint only: share of shown liked |
|---|---|---|---|---|
| 0 | 4.38 | 0.83 | 4.38 | 0.83 |
| 10 | 6.04 | 0.58 | 4.27 | 0.82 |
| 25 | 5.95 | 0.38 | 3.13 | 0.64 |
| 50 | 3.84 | 0.24 | 1.34 | 0.33 |

| Actions | Learned: owners shown nothing | Hint only: owners shown nothing |
|---|---|---|
| 0 | 0 of 200 | 0 of 200 |
| 10 | 16 of 200 | 1 of 200 |
| 25 | 49 of 200 | 45 of 200 |
| 50 | 107 of 200 | 120 of 200 |

After 50 actions, owner by owner (simulated): learned was better than hint only for 71, the same for 111 and worse for 18; it was no better than random for 115. Actions not taken because nothing was shown: 2492 of 10000.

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
| 2 | 7.8 | 25.5 | 0 of 23 | yes |
| 3 | 8.3 | 20.7 | 0 of 33 | yes |
| 4 | 6.3 | 14.5 | 0 of 43 | yes |
| 5 | 6.4 | 10.0 | 0 of 53 | yes |

Median time to use the graph again: 20.7 s; longest: 31.4 s. This includes the server's own start and the application's wait of up to 30 s after a failed attempt and 5 s between turns. Suggestions kept coming from the Java paths meanwhile. "Lists as before" compares the company and fund suggestions from the graph with those from Java while the server was down.

## 4. Speed with 5,000 items

2500 made-up companies and 2500 made-up funds (seed 13), a hint of 5 topics and 140 actions. Times are of the whole call in one process with PostgreSQL and Neo4j on the same machine, one call at a time, 200 calls after 30 to warm up. Companies, funds and fund ranking come from memory, so reading them is not in these times.

| Suggestions | Paths from | Median (ms) | p95 (ms) | Longest (ms) |
|---|---|---|---|---|
| Companies | Neo4j | 290.2 | 504.7 | 564.4 |
| Funds | Neo4j | 420.6 | 544.5 | 570.1 |
| Companies | Java | 126.8 | 162.0 | 175.6 |
| Funds | Java | 120.6 | 171.8 | 198.9 |

| Graph work | Times | Median (ms) | p95 (ms) | Longest (ms) |
|---|---|---|---|---|
| Rebuild: build the content, delete and write all | 10 | 1660.2 | 2451.4 | 2451.4 |
| Drift check: build the content, read the graph back | 10 | 201.1 | 348.9 | 348.9 |

The drift checks all finished within the application's 5 s read limit.

## Limits

- The learning figures are simulated. The simulated owner's taste is made of the same topics the ranker uses, and companies are tagged without error, so they show that learning works as designed, not that a real person would like the list.
- The behaviour of the owner (three tastes, even choice among those shown, one wrong judgement in five) is assumed. Other assumptions give other figures.
- Learning was simulated on companies only, with 200 of them. The app holds far fewer today, and with few companies the lists are much shorter.
- The shortlist signal and decay over long gaps are not simulated.
- Agreement covers generated links among the topics of one topic file.
- Recovery and speed were measured on one machine, with whatever else it was doing. They are not a load test: one user, one call at a time.
