---
created: 2024-03-09
---
# Planting plan

The pond gets **water lilies** and a few reeds. See [the budget](../Budget%20notes.md), [[Shopping list]] and [the soil part](#soil-and-water).

![a lily](../resources/water lily.png)
![a frog](resources/frog.png)
![missing](../resources/nothing here.png)
![from the web](https://example.org/remote.png)

## Tasks

- [x] Measure the pond
- [ ] Order the liner
- [ ] Ask about the étang rules

## Soil and water

| Plant | Depth (cm) | Price |
|-------|-----------:|------:|
| Lily  | 60         | 12 $  |
| Reed  | 10         | 4 $   |

It costs $5 or $10 a plant. Volume: $V = \pi r^2 h$, and as a block:

$$
\int_0^h \pi r(z)^2 \, dz
$$

```mermaid
graph TD
  A[Dig] --> B[Line]
  B --> C{Leaks?}
  C -- yes --> B
  C -- no --> D[Fill]
```

```python
def volume(r, h):
    return 3.14159 * r * r * h
```

### Notes

> Keep the fish out the first year.
