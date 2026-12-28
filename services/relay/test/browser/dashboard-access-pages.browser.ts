import { testScenes } from "./support/scene-check.ts";

testScenes((name) => !name.startsWith("phone") && !name.startsWith("agent"));
