// One live trip's stream of updates (server-sent events), kept open through hiccups.
//
// EventSource retries a dropped connection by itself, but it gives up for good on any answer that
// isn't a 200 stream: a 404 (the trip is gone), and equally a 502 while the server redeploys or a
// 503 while it's busy. Only the first means the booking is gone, so when the browser gives up we
// ask the server once what the status really is, and reopen with a growing wait unless it's gone.

const MAX_WAIT_MS = 30_000;

export class LiveSession {
    /**
     * @param url       the stream's URL
     * @param handlers  {onUpdate(update), onConnection("open"|"lost"|"gone", status)}
     */
    constructor(url, handlers, { EventSourceImpl = globalThis.EventSource, fetchImpl = globalThis.fetch?.bind(globalThis),
        setTimeoutImpl = globalThis.setTimeout?.bind(globalThis) } = {}) {
        this.url = url;
        this.handlers = handlers;
        this.EventSource = EventSourceImpl;
        this.fetch = fetchImpl;
        this.setTimeout = setTimeoutImpl;
        this.source = null;
        this.closed = false;
        this.failures = 0;
        this.retryTimer = null;
    }

    open() {
        if (this.closed) {
            return;
        }
        const source = new this.EventSource(this.url);
        this.source = source;
        source.addEventListener("update", e => {
            this.failures = 0;
            this.handlers.onUpdate(JSON.parse(e.data));
        });
        source.onopen = () => {
            this.failures = 0;
            this.handlers.onConnection("open");
        };
        source.onerror = () => {
            if (this.closed) {
                return;
            }
            if (source.readyState === this.EventSource.CLOSED) {
                this.checkWhyClosed();
            } else {
                this.handlers.onConnection("lost"); // the browser is reconnecting by itself
            }
        };
    }

    /** The browser gave up: gone (404, 403) or just unwell (anything else, or no answer)? */
    async checkWhyClosed() {
        this.source = null;
        const status = await this.statusOfStream();
        if (this.closed) {
            return;
        }
        if (status === 404 || status === 403) {
            this.close();
            this.handlers.onConnection("gone", status);
            return;
        }
        this.handlers.onConnection("lost", status);
        this.failures++;
        const wait = Math.min(MAX_WAIT_MS, 1000 * 2 ** Math.min(this.failures, 5));
        this.retryTimer = this.setTimeout(() => this.open(), wait);
    }

    /** The HTTP status the stream answers with now; 0 if the server can't be reached. */
    async statusOfStream() {
        const abort = new AbortController();
        try {
            const response = await this.fetch(this.url, { headers: { Accept: "text/event-stream" }, signal: abort.signal });
            return response.status;
        } catch {
            return 0;
        } finally {
            abort.abort(); // a 200 would stream on; we only wanted the status
        }
    }

    close() {
        this.closed = true;
        clearTimeout(this.retryTimer);
        if (this.source) {
            this.source.close();
            this.source = null;
        }
    }
}
