# Plan and navigate a tour

Each event day has its own tour. Select the event and day, then review the booths you want to visit. Live guidance can start anywhere within the event map bounds. If you start away from a mapped walkway, the map shows your position and the distance to the walkway. Once you reach it, guidance follows the walking route. Outside the map, choose a ticket entrance to preview a route. A map package can specify different entrances for each day.

The bundled C108 and C109 maps include offline walking routes around Big Sight. From a nearby parking lot, follow local signs to join the marked walkway. Guidance then continues via your ticket entrance to the first booth. Check the event’s signs for temporary queues and closures.

Starting at the entrance or current position, the planner repeatedly picks the nearest remaining booth by walking distance. It accounts for connections between halls, floor changes and the final approach to each table. This nearest-neighbor method can produce a longer route than the shortest possible tour. [Route planner](../app/src/main/java/app/gooz/android/map/routing/TourPlanner.kt)

## Adjust the plan

- **Stop order** determines which booth comes next. Add, remove or drag stops, and use undo or redo to revisit an edit.
- **Priority** records how much you want to visit a booth. Set it in **Booths** to see it in the stop list. Changing it preserves your chosen order.
- **Visited** records which booths you actually visited. If a queue is long, you can walk past and mark the booth later.

Starting a tour keeps the selected stop order. During guidance, the position arrow follows the matched route. Repeated off-route fixes trigger a new walking route to the current stop from the user's position. Navigation advances automatically on arrival. Collapse the drawer to see the current stop. A gradient shows the direction of travel, and a gray line shows estimated walking history. Between sparse location updates it follows the matched route through turns. After a reroute, short gaps within the same hall can be inferred from its connected aisles. Zoom in on a multistory venue to select a floor. Routes that change floors show a marker at the connection. [Tour plan model](../app/src/main/java/app/gooz/android/data/TourPlan.kt)

## Positioning

Before starting navigation, use the map’s lower-left floor picker to set your current floor. Positioning uses that selection when you grant foreground location access. Once positioning starts, the picker lets you browse other floors. When the route reaches a floor change, follow the signs and tap **Reached [floor]** in the drawer at the landing to continue.

The shaded circle shows the horizontal accuracy reported by Android, centred on the measured location. Its radius follows the map scale. Tap **AR** underneath the position marker during guidance to open the live ARCore camera. When positioning is weak, the same control offers sign calibration. The control follows the marker and disappears when it leaves the visible map. Stand beside a hall entrance or booth, point the camera at its label. A consistent, unique match sets your position automatically; choose a location only when several match. Recognition runs on live frames on the device. ARCore and a reliable compass can then track movement on that floor. A recent approximate position inside the walking area can start guidance. If only the accuracy circle reaches the map, confirm the start by scanning a sign. Route matching accepts recent device fixes with horizontal accuracy of 25 m or better.

### Testing location

Select your floor on the map, then start positioning in gooz. In Android Studio, open the emulator’s **Extended controls → Location** and set a point or play a route. On a USB debugging device with Android’s test-provider shell commands, use the following command to send a fix once per second for 30 seconds.

```sh
python scripts/debug_location.py --serial DEVICE_SERIAL --point 35.63136 139.79653 --accuracy 70
```

Use `--accuracy 5` for a precise fix or `--route walk.csv` for a sequence of points with columns `latitude,longitude,accuracy`. System location must be enabled. The script temporarily replaces the system GPS provider, which also affects other apps, and removes it on completion or Ctrl+C. Other system providers can still supply an accurate fix.

### Testing sign calibration away from the venue

On the C109 map, grant approximate location. When accuracy is low and your position marker is visible, tap **AR** beneath it. If only the accuracy circle reaches the map, or Android has no recent reading, use **Confirm starting location** in the route preview or tour to scan a venue sign. A ticket entrance can be used for a preview while away from the venue. For a controlled weak GPS reading with precise location enabled, use the command above with the device serial.

Display **東１ホール** in large type on another screen. In the full-screen AR view, hold the sign in view until East Hall 1 on 1F is recognised twice. This sets your location and floor in the same camera view. You can also scan another sign while following a route. On an ARCore-capable phone, move slowly in a well-lit room after confirming. During guidance, look towards the route to see the next chevron. Tap **Back to map** to check your position. If ARCore is unavailable, the camera still supports sign confirmation but cannot track subsequent movement.

On the Android emulator, select **VirtualScene** for the rear camera. Wall and Table images appear in the dining room behind the initial camera position. With the camera preview open, turn around and move through the doorway using the emulator’s virtual camera controls.
