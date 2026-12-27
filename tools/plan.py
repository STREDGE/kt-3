"""Print a targeted Gradle command. Never run the build or the selected tests."""
import argparse
from pathlib import Path
import re
import shlex


TESTS = Path(__file__).resolve().parents[1] / "core/src/test/kotlin/kt3"
PROFILES = {
    "smoke": "LevelsTest.allLevelsParse PhysicsTest.jumpHeightAndDistance MechanicsTest.poolsAreElemental",
    "levels": "LevelsTest.allLevelsParse ReachabilityTest StrictReachabilityTest CheckpointSafetyTest "
              "CounterweightTest GunsTest.bigLevelsScrollAndHaveGuns HintsTest SweepGapTest",
    "physics": "ContactPhysicsTest MovementPrecisionTest ReloadConsistencyTest PhysicsTest MechanicsTest DepthTest TrapsTest Traps3DTest GunsTest",
    "chain-bot": "ChainTest ChainFeelTest HaulTest CounterweightTest BotCommandTest BotTest DepthTest",
    "controls": "ResponsiveControlsTest ActionQueueTest ControlsTest App3DTest DepthTest.inputPacking",
    "ui": "UiShotsTest App3DTest ControlsTest",
    "progress": "UiShotsTest TrapsTest.shieldOnlyWhenRaised NetTest.secondPlayersShieldOverTheNetwork",
    "netcode": "NetTest.hostAndClientStayInSync NetTest.secondPlayersShieldOverTheNetwork "
               "App3DTest.hostChoiceHoldsForTheSession LevelsTest.allLevelsParse",
    "connectivity": "NetTest.discoveryBeacon NetTest.hostAndClientStayInSync",
    "render-2d": "LedgeDetailTest RippleFieldTest UiShotsTest LevelsTest.screenshots LevelsTest.bigLevelShots LiquidShotTest LiquidLifeTest",
    "camera": "Cam3OrbitTest Cam3AngleShotsTest Cam3ClearanceTest Cam3CliffTest Cam3Test App3DTest Frustum3Test",
    "render-3d": "Frustum3Test Cam3ClearanceTest Cam3CliffTest Cam3Test VisualPhysicsTest App3DTest Shots3DTest FrameGenTest FrameGeneration3Test GraphicsProfileTest ShadowCaster3Test FarRanges3Test",
    "assets": "SkinShotsTest CharPosesTest LightmapLoadTest WorldBudgetTest",
    "audio": "SoundTest",
    "performance": "FrameCadenceTest FrameGeneration3Test GraphicsProfileTest ShadowCaster3Test FarRanges3Test RippleFieldTest BakeTimingTest HintsSpeedTest LiquidSpeedTest WorldBudgetTest",
}


def test_index():
    """Index the simple top-level Kotlin test classes used in this repository."""
    methods = {}
    for path in TESTS.glob("*.kt"):
        # A file such as HintsTest.kt can contain several test classes.
        for block in re.split(r"(?m)(?=^class\s+)", path.read_text(encoding="utf-8")):
            name = re.match(r"class\s+(\w+Test)\b", block)
            if name:
                methods[name[1]] = set(re.findall(r"@Test\s+fun\s+(\w+)\s*\(", block))
    return methods


def select(profiles, methods):
    chosen = set()
    for profile in profiles:
        for query in PROFILES[profile].split():
            cls, _, method = query.partition(".")
            if not methods.get(cls) or (method and method not in methods[cls]):
                raise SystemExit(f"Проверь фильтр {query} в профиле {profile}")
            chosen.add(query)
    return sorted(q for q in chosen if "." not in q or q.split(".")[0] not in chosen)


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description="Печать команды проверки kt-3 без запуска Gradle.")
    parser.add_argument("profiles", nargs="*", metavar="PROFILE", help=", ".join(PROFILES))
    parser.add_argument("--check", action="store_true", help="Сверить все профили с тестами Kotlin")
    args = parser.parse_args()
    if args.check:
        select(PROFILES, test_index())
        print(f"Фильтры найдены в исходниках. Профилей проверено: {len(PROFILES)}.")
    elif not args.profiles:
        parser.print_help()
    else:
        for key in args.profiles:
            if key not in PROFILES:
                parser.error(f"Нет профиля {key}. Доступны {', '.join(PROFILES)}")
        command = ["./gradlew", ":core:test", "--rerun"]
        for query in select(args.profiles, test_index()):
            command.extend(["--tests", "kt3." + query])
        print(shlex.join(command))
