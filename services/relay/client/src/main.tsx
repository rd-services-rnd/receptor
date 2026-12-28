import "./styles/index.css";
import { render } from "preact";
import { App } from "./app/app.tsx";

const root = document.getElementById("dashboard");
if (root !== null) render(<App />, root);
