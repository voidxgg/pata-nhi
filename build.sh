#!/usr/bin/env bash
# Builds target/Soulbound.jar  (needs JDK 21 + Maven)  and zips the resource pack.
set -e
mvn -B package
( cd resourcepack && rm -f ../Soulbound-ResourcePack.zip && zip -r ../Soulbound-ResourcePack.zip . )
echo "Done: target/Soulbound.jar  +  Soulbound-ResourcePack.zip"
