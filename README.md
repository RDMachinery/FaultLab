# Fault Lab

**Evolved networks of switches learn how a healthy machine behaves, then notice when it stops.**

![A sticking valve, caught](images/sticking-valve.png)

This is a small bottling line. The networks can't see the bottles or the tank. They see only 15 signals, each on or off. Nobody shows them a fault. They watch the machine while it is well, and each network learns to guess what one signal will do next. When they start being surprised, something has changed.

## Running it

You need Java 17 or later. There is nothing to install or build.

```
java FaultLab.java
```

It learns for 30 seconds. Then break something, or press **Break one, don't tell me** and see whether you can beat it.

## How it works

- **One network for each signal.** It has up to 16 gates. Each gate has two wires and a four-line table saying what to do in each case. A wire can go to another gate, or to any signal: now, up to 15 ticks ago, or "has it been unchanged for this long?"
- **Evolution finds the wiring.** A network scores well if the recording surprises it little, and every gate it uses counts against it. A line that stops improving is started again, and two networks can have a child with one answer from each.
- **64 moments at once.** Each gate works on a whole machine word, so about 1.5 million networks a second get tried on two cores.
- **Suspicion builds up.** The networks give odds, not certainties. An odd tick adds to a running tally and an ordinary one wears it down. The alarm level is set on a separate healthy recording.

![The network that watches the reject gate](images/gate-network.png)

## How well it works

There are two rivals. The **stopwatch** knows the longest and shortest time each signal ever stays on or off. The **table** remembers what followed every pattern on the panel.

![Results of one set of trials](images/trials.png)

Six sets of networks were bred, and each was tried on 20 machines per fault. The times are the typical number of ticks before the alarm, from the best set to the worst. A bottle passes about every 24 ticks. The stopwatch doesn't change from set to set, so it was tried on 20 machines.

| Fault | Networks: noticed | Networks: ticks | Stopwatch: noticed | Stopwatch: ticks |
|---|---|---|---|---|
| Filling valve sticks | 120 of 120 | 40–378 | 20 of 20 | 157 |
| Dirty electric eye | 120 of 120 | 37–47 | 20 of 20 | 21 |
| Belt slips | 120 of 120 | 123–224 | 20 of 20 | 178 |
| Nozzle half blocked | 120 of 120 | 31–73 | 20 of 20 | 18 |
| Tired pump | 120 of 120 | 1,170–1,528 | 20 of 20 | 278 |
| Leaking tank | 120 of 120 | 1,005–1,046 | 20 of 20 | 188 |
| Capper misses | 120 of 120 | 1,421–2,085 | 11 of 20 | 3,233 |
| Reject gate jammed | 120 of 120 | 1,510–2,585 | 20 of 20 | 4,807 |
| Heater half burnt out | 120 of 120 | 17–19 | 20 of 20 | 15 |
| Gate out of step | 114 of 120 | 2,145–6,190 | never | never |
| Crossed wires | 120 of 120 | 173–423 | 20 of 20 | 291 |

The stopwatch is quicker when something takes too long. The networks win when the timing is right but things happen in the wrong order. Use both.

## What it gets wrong

- **False alarms.** The networks raised 10 in 600 healthy runs of 11,500 ticks. The stopwatch raised none in 100.
- **The wrong culprit.** The networks name the signal that surprised them most. Over 1,100 faults, that was the faulty part's own signal about 56% of the time. For a slipping belt it was 1 in 100, because everything after the belt runs late.
- **Luck.** One set of networks in the six found "Gate out of step" only 15 times in 20. **Learn for longer** may help.
- **It is a simulation.** The machine and its faults were made for this program. It has not been tried on a real machine.

![The gate is at fault, and the networks accuse the belt](images/gate-out-of-step.png)

## Your own machine

Press **Learn my own recording**, then **Check a recording**. Both are CSV files with names on the first line and one line per tick. Every cell is 0 or 1. You can have up to 30 signals. The healthy recording needs at least 3,000 lines, and many more is better. The first 300 lines of the recording being checked are used only for settling in.

## Without the window

```
java FaultLab.java --test
java FaultLab.java --trials 30 1
java FaultLab.java --record healthy.csv 40000
java FaultLab.java --record broken.csv 5000 LEAK
java FaultLab.java --check healthy.csv broken.csv
```

## It isn't a new idea

- P. J. Rivera Torres, C. Chen, S. Rodríguez González and O. Llanes Santiago, [A Learning Probabilistic Boolean Network Model of a Manufacturing Process with Applications in System Asset Maintenance](https://www.ncbi.nlm.nih.gov/pmc/articles/PMC12110106/), *Entropy*, 2025. Boolean networks that learn, applied to a simulated ultrasound welding station. Their switches choose between rules by chance, and learning shifts the odds. The wiring is fixed. Here, evolution finds the wiring. The two have not been compared. Rivera Torres has published on Boolean networks and industrial machines since at least 2018.
- S. Kauffman, 1969, for networks of switches in the first place.

## Credits

By Mario Gianota, with Claude.
