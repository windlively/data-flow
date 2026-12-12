#!/bin/sh
set -eu
npm run build
scp -r dist/data-flow-view/* root@cygnus.ink:/usr/nginx/html/
