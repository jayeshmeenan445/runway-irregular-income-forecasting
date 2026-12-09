(function () {
    "use strict";

    function attachAccountSelector() {
        const selector = document.getElementById("accountId");
        if (selector && selector.form) {
            selector.addEventListener("change", function () {
                selector.form.requestSubmit();
            });
        }
    }

    function attachScenarioForm() {
        const form = document.querySelector('form[action$="/scenarios/run"]');
        if (!form) {
            return;
        }

        const income = document.getElementById("incomeStreamId");
        const delay = document.getElementById("delayDays");
        const remove = document.getElementById("removeIncome");
        const oneOffAmount = document.getElementById("oneOffAmount");
        const oneOffDate = document.getElementById("oneOffDate");
        const bill = document.getElementById("recurringBillId");
        const changedBillAmount = document.getElementById("changedBillAmount");

        function updateIncomeControls() {
            const hasIncome = Boolean(income && income.value);
            if (delay) {
                delay.disabled = !hasIncome || (remove && remove.checked);
                if (!hasIncome || (remove && remove.checked)) {
                    delay.value = "0";
                }
            }
            if (remove) {
                remove.disabled = !hasIncome;
                if (!hasIncome) {
                    remove.checked = false;
                }
            }
        }

        function updateOneOffControls() {
            const hasAmount = Boolean(oneOffAmount && oneOffAmount.value.trim());
            if (oneOffDate) {
                oneOffDate.required = hasAmount;
                if (!hasAmount) {
                    oneOffDate.value = "";
                }
            }
        }

        function updateBillControls() {
            const hasBill = Boolean(bill && bill.value);
            if (changedBillAmount) {
                changedBillAmount.required = hasBill;
                if (!hasBill) {
                    changedBillAmount.value = "";
                }
            }
        }

        if (income) {
            income.addEventListener("change", updateIncomeControls);
        }
        if (remove) {
            remove.addEventListener("change", updateIncomeControls);
        }
        if (oneOffAmount) {
            oneOffAmount.addEventListener("input", updateOneOffControls);
        }
        if (bill) {
            bill.addEventListener("change", updateBillControls);
        }

        updateIncomeControls();
        updateOneOffControls();
        updateBillControls();

        form.addEventListener("submit", function (event) {
            const hasIncomeAction = income && income.value
                && ((Number(delay.value) > 0) || (remove && remove.checked));
            const hasOneOff = oneOffAmount && oneOffAmount.value.trim()
                && oneOffDate && oneOffDate.value;
            const hasBillChange = bill && bill.value
                && changedBillAmount && changedBillAmount.value.trim();

            if (!hasIncomeAction && !hasOneOff && !hasBillChange) {
                event.preventDefault();
                window.alert("Add at least one scenario change before calculating.");
            }
        });
    }

    function renderComparisonChart() {
        const canvas = document.getElementById("scenarioChart");
        const table = document.getElementById("scenarioComparisonData");
        if (!canvas || !table) {
            return;
        }

        const status = document.getElementById("scenarioChartStatus");
        if (typeof window.Chart === "undefined") {
            if (status) {
                status.hidden = false;
            }
            return;
        }

        const rows = Array.from(table.querySelectorAll("tbody tr"));
        if (rows.length === 0) {
            if (status) {
                status.hidden = false;
            }
            return;
        }

        let formatter;
        try {
            formatter = new Intl.NumberFormat(undefined, {
                style: "currency",
                currency: canvas.dataset.currency
            });
        } catch (error) {
            if (status) {
                status.textContent = "The account currency could not be formatted.";
                status.hidden = false;
            }
            return;
        }

        const scale = Math.pow(10, formatter.resolvedOptions().maximumFractionDigits);
        const major = function (value) {
            return Number(value) / scale;
        };

        const values = rows.map(function (row) {
            return {
                date: row.dataset.date,
                baseP10: major(row.dataset.baseP10),
                baseP50: major(row.dataset.baseP50),
                baseP90: major(row.dataset.baseP90),
                scenarioP10: major(row.dataset.scenarioP10),
                scenarioP50: major(row.dataset.scenarioP50),
                scenarioP90: major(row.dataset.scenarioP90)
            };
        });

        new window.Chart(canvas, {
            type: "line",
            data: {
                labels: values.map(function (point) {
                    return point.date;
                }),
                datasets: [
                    {
                        label: "Baseline P90",
                        data: values.map(function (point) { return point.baseP90; }),
                        borderColor: "rgba(15, 107, 84, 0.25)",
                        pointRadius: 0,
                        borderWidth: 1
                    },
                    {
                        label: "Baseline P10–P90 range",
                        data: values.map(function (point) { return point.baseP10; }),
                        borderColor: "rgba(15, 107, 84, 0.25)",
                        backgroundColor: "rgba(15, 107, 84, 0.10)",
                        pointRadius: 0,
                        borderWidth: 1,
                        fill: "-1"
                    },
                    {
                        label: "Baseline P50",
                        data: values.map(function (point) { return point.baseP50; }),
                        borderColor: "#0F6B54",
                        backgroundColor: "#0F6B54",
                        pointRadius: 0,
                        borderWidth: 2,
                        fill: false
                    },
                    {
                        label: "What-if P90",
                        data: values.map(function (point) { return point.scenarioP90; }),
                        borderColor: "rgba(180, 83, 9, 0.25)",
                        pointRadius: 0,
                        borderWidth: 1
                    },
                    {
                        label: "What-if P10–P90 range",
                        data: values.map(function (point) { return point.scenarioP10; }),
                        borderColor: "rgba(180, 83, 9, 0.25)",
                        backgroundColor: "rgba(180, 83, 9, 0.10)",
                        pointRadius: 0,
                        borderWidth: 1,
                        fill: "-1"
                    },
                    {
                        label: "What-if P50",
                        data: values.map(function (point) { return point.scenarioP50; }),
                        borderColor: "#B45309",
                        backgroundColor: "#B45309",
                        pointRadius: 0,
                        borderWidth: 2,
                        fill: false
                    }
                ]
            },
            options: {
                responsive: true,
                maintainAspectRatio: false,
                interaction: {
                    mode: "index",
                    intersect: false
                },
                plugins: {
                    tooltip: {
                        callbacks: {
                            label: function (context) {
                                return context.dataset.label + ": "
                                    + formatter.format(context.parsed.y);
                            }
                        }
                    }
                },
                scales: {
                    y: {
                        ticks: {
                            callback: function (value) {
                                return formatter.format(value);
                            }
                        }
                    }
                }
            }
        });
    }

    document.addEventListener("DOMContentLoaded", function () {
        attachAccountSelector();
        attachScenarioForm();
        renderComparisonChart();
    });
})();
