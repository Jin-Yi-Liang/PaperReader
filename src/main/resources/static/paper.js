document.addEventListener("DOMContentLoaded", () => {

    const paragraphs = document.querySelectorAll(
        "article [data-element-id]"
    );

    paragraphs.forEach(paragraph => {

        const button = document.createElement("button");

        button.textContent = "translate";
        button.className = "translate-button";

        button.addEventListener("click", () => {

            translateParagraph(paragraph, button);
        });

        paragraph.after(button);
    });
});


async function translateParagraph(paragraph, button) {

    const text = paragraph.textContent.trim();

    button.disabled = true;
    button.textContent = "translating...";

    try {

        const response = await fetch("/model/translate", {

            method: "POST",

            headers: {
                "Content-Type": "application/json"
            },

            body: JSON.stringify({ text })
        });

        if (!response.ok) {
            const errorBody = await response.text();

            throw new Error(
                `HTTP ${response.status}: ${errorBody}`
            );
        }

        const data = await response.json();

        const translation = document.createElement("div");

        translation.className = "paper-translation";
        translation.textContent = data.translation;

        button.after(translation);

        button.textContent = "translated";

    } catch (error) {

        button.disabled = false;
        button.textContent = "re-translate";

        console.error(error);
    }
}