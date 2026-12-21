export function when(value: string) {
  const day = value.slice(0, 10);
  const time = value.slice(11, 16);
  return day.split("-").reverse().join("/") + " às " + time;
}
