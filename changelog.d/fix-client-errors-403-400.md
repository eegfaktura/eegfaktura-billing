### Changed (contract with eegfaktura-web and other callers)
- **A tenant refused in a controller answers 403, unreadable JSON and a malformed id answer 400** (known-errors #20, #31). Until now
  every controller except the mail template API answered these with 500. The body keeps its shape (`httpStatus`,
  `exception`); the 403 carries the message „Access denied“. eegfaktura-web needs no change. A caller that recognised a
  refused tenant by the 500 has to read the 403 first.

### Fixed
- **`mvnw` honours `JAVA_HOME`** (known-errors 261104-mm2). The wrapper blanked it and built with the first `javac` on
  the `PATH`.
