import { fileURLToPath } from 'node:url';
import { createElement, type ReactElement } from 'react';
import { renderToStaticMarkup } from 'react-dom/server';
import { createServer } from 'vite';

/** Node cannot read TSX, so the build tool turns the pages into something it can. */
export const pageServer = () =>
  createServer({
    root: fileURLToPath(new URL('../', import.meta.url)),
    appType: 'custom',
    logLevel: 'silent',
    server: { middlewareMode: true, hmr: false, watch: null, ws: false },
  });

export const html = (component: (props: any) => unknown, props: object = {}) =>
  renderToStaticMarkup(createElement(component as never, props));

const textOf = (node: any): string =>
  Array.isArray(node) ? node.map(textOf).join('') : typeof node === 'object' && node ? textOf(node.props.children) : String(node ?? '');

/** The buttons of a component without state, so that a click can be made without a browser. */
export function buttons(tree: unknown): Map<string, () => void> {
  const found = new Map<string, () => void>();
  const walk = (node: any) => {
    if (Array.isArray(node)) {
      node.forEach(walk);
    } else if (node && typeof node === 'object') {
      const element = node as ReactElement<any>;
      if (typeof element.type === 'function') {
        walk((element.type as (props: object) => unknown)(element.props));
      } else if (element.type === 'button') {
        found.set(textOf(element.props.children), element.props.onClick);
      } else {
        walk(element.props.children);
      }
    }
  };
  walk(tree);
  return found;
}
