# Night and day prints

**Design proposal · I-80 from Utah to California · 644 miles**

Try the route treatment and type hierarchy together first. The route should tell you where the driver went, and the distance should be legible before you open a Story full screen. The same trip appears in each study so the differences come from the artwork.

## Map cards

![Night Highway with a warm line of light and Road Atlas with an inked route on paper](pair.png)

| | Proposed change | What to look for at phone size |
|---|---|---|
| [Night Highway](nightHighway.png) | Give the amber line a pale centre and two soft bands of light. Shade the crossed states lightly and let their borders fade before the numbers. | Follow the tight bends west of Salt Lake City. The centre of the line should stay sharp through the glow. |
| [Road Atlas](roadAtlas.png) | Use warm paper, a dark edge under the orange ink, margin ticks, an A–D grid and a scale based on the map projection. Carry the engraving pattern into the elevation strip. | Look at the California border near Donner Summit. The route, state line and grid should each read differently. |

Both versions put the date, destination and I-80 shield in the same place. Distance gets the largest type. Moving time and the highest point share a narrow column. The triangle on the map and the dot on the profile identify the same summit. The three state abbreviations carry the place information so the proposed layout can omit the state-count chip.

Compare the shipping [Night Highway](../../../App/Resources/ShareStyles/nightHighway.jpg) and [Road Atlas](../../../App/Resources/ShareStyles/roadAtlas.jpg) picker thumbnails. The thumbnails use a different sample date. Use them to compare the layout at small size.

## Print over a photo

![Light type on the star field and dark type on the bright sky](photo-pair.png)

The two files below have transparent backgrounds. The photos appear only in the comparison above.

| Overlay | Proposed change |
|---|---|
| [Light ink for night photos](light-ink.png) | Soften the shadow on the title and mileage while keeping a tighter shadow under the small labels. Leave the stars visible through the elevation profile. |
| [Dark ink for daylight photos](dark-ink.png) | Give the route a thin dark casing across bright clouds. Keep the profile open and give the large numerals a soft pale edge. |

The open profile is the change worth testing first on photos. It leaves more of the driver's picture visible. Keep the photo version's summit dot aligned with the route, which runs right to left here. The map cards retain their existing start-to-finish profile direction.

## Before adopting a style

- Check a short trip, a very long title, a recording gap and a trip with no elevation. Preserve the approximate rings, dotted gaps, optional fields and the driver's Details choices.
- Compare at 180 × 320 and 1080 × 1920. Test small text against both bright clouds and dark ground with the [existing Print contrast criteria](../print/README.md#checks-run-by-the-generator). These studies have not passed the full photo contrast suite.
- For a photo with bright sky and dark ground, consider the contrast under the title, route and numbers when selecting ink. Keep one choice throughout a video.
- If adopted, move styling into [design tokens](../../tokens.json), keep collision handling in the shared core and verify matched iOS and Android exports. Cache static map decoration and reuse the artwork for held video frames.

## Reproduce the studies

Run from the repository root with Node and the locked design dependencies.

```sh
npm ci --prefix Tools/design
node Tools/design/night-day-study.mjs
```

The [generator](../../../Tools/design/night-day-study.mjs) reads the [I-80 contract fixtures](../../../android/contract/fixtures/), bundled fonts, Interstate shield and RoadPrint mark. It uses the two [sample photo backdrops](../../../Tools/design/fixtures/photos/README.md) from Arches National Park and Trixia Lao. Map boundaries come from RoadPrint's Natural Earth data.

The script checks the map endpoint rings, text placement, output height and solid overlay pixels against the Story margins. Label anchors are tuned for this one fixture. The generator and previews live outside both app targets.
