// Writes the catalog the JVM clients read (creativity/data/graph/): the concept rows and mechanism definitions
// from app/creativity-data.mjs (itself generated from creativity/data/*.tsv), and, given --embeddings <file>, the
// vector catalog built by scripts/embeddings.py. tests/graph-data.test.mjs fails when the committed files drift.
import {readFileSync, writeFileSync, mkdirSync} from 'node:fs';
import {CONCEPT_ROWS, MECHANISM_DEFINITIONS} from '../app/creativity-data.mjs';

export const OUT = new URL('../creativity/data/graph/', import.meta.url);
export const conceptRowsText = () => CONCEPT_ROWS.join('\n') + '\n';
export const definitionsText = () => Object.entries(MECHANISM_DEFINITIONS).map(([id, text]) => id + '\t' + text).join('\n') + '\n';

if (import.meta.url === `file://${process.argv[1]}`) {
  mkdirSync(OUT, {recursive: true});
  writeFileSync(new URL('concept-rows.tsv', OUT), conceptRowsText());
  writeFileSync(new URL('definitions.tsv', OUT), definitionsText());
  const i = process.argv.indexOf('--embeddings');
  if (i > 0) {
    const {embeddingMetadata, embeddingRows} = await import(new URL(process.argv[i + 1], `file://${process.cwd()}/`).href);
    writeFileSync(new URL('embeddings.json', OUT), JSON.stringify(embeddingMetadata, null, 2) + '\n');
    writeFileSync(new URL('embeddings.tsv', OUT), embeddingRows.join('\n') + '\n');
  }
}
