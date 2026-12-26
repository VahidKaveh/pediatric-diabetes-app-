/* Neutral stub in the exported source package: the real module
   embeds the in-app source snapshot and family scrub patterns,
   which must not ship. This stub keeps imports working. */
export interface SourceFile { path: string; content: string }
export function scrubFamilyIdentifiers(text: string): string {
  return text;
}
export function sourcePackageFiles(): SourceFile[] { return []; }
