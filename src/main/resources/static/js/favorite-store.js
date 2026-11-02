/* Compatibility entry point: site.js owns the shared favorites store. */
(() => { 'use strict'; if (!window.Qaryati?.favorites) throw Error('Load site.js before favorite-store.js'); })();
