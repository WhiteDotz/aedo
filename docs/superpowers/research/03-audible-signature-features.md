# Audible app signature features (agent 3, 2026-10-18)
## Player
- Skip ±30 default, configurable 10/15/20/30/60/90
- Speed 0.5-3.5x, .1 steps (fine .05), per-title persists + synced; global default separate
- Sleep timer: presets + custom saved; alert at end to extend same/new; shake-to-extend within 30s of fade; end-of-chapter; 2026 redesign made it 2 taps (users hate)
- Clips: +Clip saves 30s, trim 5-44s, note text; every clip = bookmark. Critique: bookmark feedback momentary flash, markers not on scrubber
- Listen Log: per-title sessions (start, pause, duration), replay section
- Car Mode: 4 big buttons (Alexa, play/pause, -30, bookmark); auto-launch on car BT
- Button-Free: tap=play/pause, swipe L/R=∓30, long-press=clip
## Library
- Tabs: Audiobooks/Podcasts/Wishlist/Lists/Authors/Series/Genres; filters Not started/In progress/Downloaded/Finished
- Sort Recent/Title/Author/Length/Narrator/Release
- Download quality Standard/High, wifi-only
- Complaints: promo-heavy Home, no local import, poorly organized
## Whispersync -> "Read & Listen"
- Immersion reading in-app Feb 2026 (word highlight); Page Sync Aug 2026 (scan print page -> jump)
- Conflict: "furthest position" prompt, sometimes backwards; sync lag 1-2 min
## Stats
- Listening stats, top genres, share. Badges: The Stack, 7-Day Stretch, The Closer, Marathoner, Mount Everest, Nibbler, Dabbler, Sampler, Collector, High Noon, Night Owl, Daily Dipper, Weekend Warrior, Repeat Listener, Stenographer...
- Audible Rewards Jun 2026: listening day = >=5 min
## Audio: Dolby Atmos; pitch-preserving time-stretch "smooth"
## 2025-26: AI narration, Character Guide, Visual Explorer; NO transcripts/recaps
## Complaints: losing position 13.9% of negatives, sleep timer not stopping, car/BT, data drain, login loops, place reset in long books
## Metadata model
- chapter_info{brandIntroDurationMs, brandOutroDurationMs, runtime_length_ms, chapters[{title,start_offset_ms,length_ms,chapters[]}]}
- fields: asin,title,subtitle,authors[],narrators[],series[{title,sequence}],genres,runtime_length_min,release_date,language,publisher,product_images{500}
- covers 252..1215 px square
- Design: position=ms+device_id+timestamp with "jump to furthest?" prompt; per-title speed; clips=(start_ms,end_ms,note); session log separate from bookmarks
## Mexico: no Audible store; Spotify audiobooks MX Oct 2026, Storytel, Beek, Bookmate. Assume mixed library.
