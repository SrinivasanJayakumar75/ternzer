import React from 'react';
import { renderToString } from 'react-dom/server';
import { StaticRouter } from 'react-router-dom/server';
import App from './App';
import { headFor } from './seo';

export { headFor };

export function render(url: string) {
  return renderToString(
    React.createElement(StaticRouter, { location: url }, React.createElement(App)),
  );
}
