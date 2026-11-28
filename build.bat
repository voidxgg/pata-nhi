@echo off
REM Builds target\Soulbound.jar (needs JDK 21 + Maven on PATH)
call mvn -B package
echo.
echo Jar: target\Soulbound.jar
echo Resource pack: zip the CONTENTS of the "resourcepack" folder (pack.mcmeta must be at the zip root).
