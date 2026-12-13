// A tiny element builder: text always goes in as text nodes, never as HTML, so place names and
// server messages can't inject markup.

/**
 * h("button", {class: "primary", onClick: fn, disabled: true}, "Book") → <button class="primary" disabled>Book</button>
 * Attributes: on* are listeners, class/className a class, true a boolean attribute, false/null left out.
 */
export function h(tag, attrs = {}, ...children) {
    const node = tag === "svg" || tag === "path" || tag === "circle" || tag === "rect"
        ? document.createElementNS("http://www.w3.org/2000/svg", tag) : document.createElement(tag);
    for (const [key, value] of Object.entries(attrs ?? {})) {
        if (value === false || value === null || value === undefined) {
            continue;
        }
        if (key.startsWith("on") && typeof value === "function") {
            node.addEventListener(key.slice(2).toLowerCase(), value);
        } else if (key === "class" || key === "className") {
            node.setAttribute("class", value);
        } else if (key === "style" && typeof value === "object") {
            Object.assign(node.style, value);
        } else {
            node.setAttribute(key, value === true ? "" : String(value));
        }
    }
    append(node, children);
    return node;
}

function append(node, children) {
    for (const child of children.flat(Infinity)) {
        if (child === null || child === undefined || child === false) {
            continue;
        }
        node.append(child instanceof Node ? child : document.createTextNode(String(child)));
    }
}

/** Small stroke icons, drawn inline so they take the text colour. */
export function icon(name, size = 18) {
    const paths = {
        pin: "M9 16s5-4.6 5-8.5A5 5 0 0 0 4 7.5C4 11.4 9 16 9 16z",
        target: "M9 2.5a6.5 6.5 0 1 0 0 13 6.5 6.5 0 1 0 0-13zM9 7a2 2 0 1 0 0 4 2 2 0 1 0 0-4z",
        check: "M4 9.5l3.5 3.5L14 5.5",
        walk: "M8 2.5a1.5 1.5 0 1 0 3 0 1.5 1.5 0 1 0-3 0M8.5 6l-2 3 2 1.5-1 5M8.5 6l2.5 2.5 2.5.5M11 10.5l1 5",
        back: "M11 4L6 9l5 5",
        play: "M5 3.5v11l9-5.5z",
        swap: "M5 3v12M5 15l-2.5-2.5M5 15l2.5-2.5M13 15V3M13 3l-2.5 2.5M13 3l2.5 2.5",
        external: "M10 3h5v5M15 3l-7 7M13 11v4H3V5h4"
    };
    return h("svg", { width: size, height: size, viewBox: "0 0 18 18", "aria-hidden": "true", class: "icon" },
        h("path", { d: paths[name], fill: name === "play" ? "currentColor" : "none", stroke: "currentColor",
            "stroke-width": "1.7", "stroke-linecap": "round", "stroke-linejoin": "round" }));
}
