// Local image retention for make docker-clean. Never remove arbitrary image IDs or force removal.
import { capture, err, exit, lines, run } from "./lib/check.ts";

const REPOSITORY = "ghcr.io/apolenkov/memocards";
const KEEP_IMAGES = 3;
const IMAGE_FORMAT = "{{.CreatedAt}}|{{.ID}}|{{.Repository}}|{{.Tag}}";

interface ImageTag {
  readonly created: number;
  readonly imageId: string;
  readonly reference: string;
}

function parseImage(row: string): ImageTag | undefined {
  const [date, imageId, repository, tag, ...extra] = row.split("|");
  if (tag === "<none>") return undefined;
  const created = Date.parse(date ?? "");
  if (
    extra.length > 0 ||
    repository !== REPOSITORY ||
    !tag ||
    !imageId ||
    !/^[\w][\w.-]{0,127}$/u.test(tag) ||
    !/^sha256:[\da-f]{64}$/u.test(imageId) ||
    !Number.isFinite(created)
  ) {
    err("Unexpected Docker image listing; no tags removed");
    exit(1);
  }
  return { created, imageId, reference: `${REPOSITORY}:${tag}` };
}

async function removeTag(image: ImageTag): Promise<number> {
  // Do not run cleanup alongside a local image build. Recheck the exact tag
  // immediately before removal to catch a tag changed since listing the images.
  const inspected = await capture([
    "docker",
    "image",
    "inspect",
    "--format",
    "{{.Id}}",
    image.reference,
  ]);
  if (inspected.rc !== 0) exit(inspected.rc);
  if (inspected.stdout !== image.imageId) {
    err(`Image tag changed during cleanup: ${image.reference}; retry after builds finish`);
    exit(1);
  }
  return run(["docker", "image", "rm", "--no-prune", image.reference]);
}

const listed = await capture(
  ["docker", "images", REPOSITORY, "--no-trunc", "--format", IMAGE_FORMAT],
  {
    env: { ...process.env, TZ: "UTC" },
  },
);
if (listed.rc !== 0) exit(listed.rc);
const images = lines(listed.stdout)
  .map(parseImage)
  .filter((image) => image !== undefined)
  .toSorted(
    (left, right) => right.created - left.created || left.imageId.localeCompare(right.imageId),
  );
const keep = new Set([...new Set(images.map((image) => image.imageId))].slice(0, KEEP_IMAGES));
const removalStatus = await images
  .filter((image) => !keep.has(image.imageId))
  .reduce(async (previous, image) => {
    const earlier = await previous;
    const status = await removeTag(image);
    return status === 0 ? earlier : status;
  }, Promise.resolve(0));
if (removalStatus !== 0) exit(removalStatus);
