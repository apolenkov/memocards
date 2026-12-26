// Lines of docker images as the trim tasks ask for them: creation time, id and tag, the newest image first.
const LETTERS = "edcba";
const ID_WIDTH = 12;

/** The id of an image: one letter, from a (the newest release) to e (the oldest). */
export function imageId(letter: string): string {
  return letter.repeat(ID_WIDTH);
}
/** One line for the image with that id; e was made on December 1, a on December 5. */
export function imageLine(letter: string, tag: string): string {
  const day = LETTERS.indexOf(letter) + 1;
  return `2026-12-0${String(day)} 10:00:00 +0000 UTC|${imageId(letter)}|${tag}`;
}
/** Five releases, the newest first. */
export const FIVE_IMAGES = [
  imageLine("a", "0.5"),
  imageLine("b", "0.4"),
  imageLine("c", "0.3"),
  imageLine("d", "0.2"),
  imageLine("e", "0.1"),
];
