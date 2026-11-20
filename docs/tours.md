# Plan and navigate a tour

Each event day has its own tour. Select the event and day, then review the booths you want to visit. Inside the venue, the route can start from your current position. Outside, choose the entrance for your ticket. A map package can specify different entrances for each day.

Starting at the entrance or current position, the planner repeatedly picks the nearest remaining booth by walking distance. It accounts for connections between halls, floor changes and the final approach to each table. This nearest-neighbor method can produce a longer route than the shortest possible tour. [Route planner](../app/src/main/java/app/gooz/android/map/TourPlanner.kt)

## Adjust the plan

- **Stop order** determines which booth comes next. Add, remove or drag stops, and use undo or redo to revisit an edit.
- **Priority** records how much you want to visit a booth. Set it in **Booths** to see it in the stop list. Changing it preserves your chosen order.
- **Visited** records which booths you actually visited. If a queue is long, you can walk past and mark the booth later.

Starting a tour fixes the route for that run. Navigation advances automatically on arrival. Collapse the drawer to see the current stop. A gradient shows the direction of travel, and a gray line traces the part already walked. Zoom in on a multistory venue to select a floor. Routes that change floors show a marker at the connection. [Tour plan model](../app/src/main/java/app/gooz/android/data/TourPlan.kt)

## Rehearse a route

Debug and Preview builds simulate walking along the route. You can pause, change speed or replay it. The compass orients the position arrow. Release does not yet track live walking positions. Door, aisle and entrance locations depend on the map data. Follow on-site signs for queues and temporary closures.
