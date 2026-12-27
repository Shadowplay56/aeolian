# Progress

- [x] **1. Foundation:** project, config, scheduler, climate and wind service, debug commands, CI build, game-test setup.
  - Also done early, because blocks placed before it exists can never be recognised: placed-block tracking.
  - [ ] User playtest
- [ ] **2. Dunes:** solver with unit tests, then in-world sand, then villages. *Go/no-go for the whole idea: before/after screenshots or heightmaps at 0, 25, 100 and 200 sweeps.*
  - Sand loop tested on hilly ground and with two separate players
  - Let the user compare 0.5 and 1 sweep per day
  - `/aeolian simulate`
- [ ] **3. Early game:** steps 1 to 10, felling, thirst.
  - Loose rocks everywhere, dead trees within about 150 blocks of any desert position
  - Progression test also lists every vanilla recipe or drop that skips a step
- [ ] **4. Seasons and leaves.**
- [ ] **5. Snow:** stacking, drifts, roofs, ice, blizzards, body temperature and warm clothing.
  - Unit tests: snow never slides uphill, a steep slope can hold 10 layers
- [ ] **6. Avalanches, thaw, puddles.**
- [ ] **7. Iron, animals, wool, armour weight.**
- [ ] **8. Caves:** collapse, beams, bad air. `/aeolian debug stability` and `air`
- [ ] **9. Summer:** drying ponds, wildfire, mud, wet wood.
- [ ] **10. Balance, polish, performance, README and credits.**
