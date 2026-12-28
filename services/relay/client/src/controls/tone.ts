export enum Tone {
  Good = "ok",
  Attention = "ask",
  Problem = "danger",
  Quiet = "idle",
}

export interface StateText {
  tone: Tone;
  word: string;
}
