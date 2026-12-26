import { createConnection, createServer } from 'node:net';

const PIPE = process.platform === 'win32' ? '\\\\.\\pipe\\v-signal-server' : '\0v-signal-server';

/**
 * Makes sure that only one server runs on this computer, because two would send every alert twice. Returns false
 * when there is one already. [stop] is called when stopRunning asks for it.
 */
export const claim = (stop: () => void, pipe = PIPE): Promise<boolean> =>
  new Promise((done, fail) => {
    const server = createServer((socket) => {
      socket.on('error', () => {});
      socket.end();
      stop();
    });
    server.on('error', (error: NodeJS.ErrnoException) =>
      error.code === 'EADDRINUSE' || error.code === 'EACCES' ? done(false) : fail(error),
    );
    server.listen(pipe, () => done(true));
    server.unref();
  });

/** Checks whether the server is already running without asking it to stop. */
export const isRunning = (pipe = PIPE): Promise<boolean> =>
  new Promise((done, fail) => {
    const probe = createServer();
    probe.once('error', (error: NodeJS.ErrnoException) =>
      error.code === 'EADDRINUSE' || error.code === 'EACCES' ? done(true) : fail(error),
    );
    probe.listen(pipe, () => probe.close(() => done(false)));
  });

/** Asks the running server to finish its check and stop. Returns false when none runs. */
export const stopRunning = (pipe = PIPE): Promise<boolean> =>
  new Promise((done) => {
    const socket = createConnection(pipe);
    socket.on('connect', () => done(true));
    socket.on('error', () => done(false));
    socket.resume();
  });
