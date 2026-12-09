(function () {
    "use strict";

    function attachAccountSelector() {
        const accountSelector = document.getElementById("accountId");
        if (!accountSelector || !accountSelector.form) {
            return;
        }

        accountSelector.addEventListener("change", function () {
            accountSelector.form.requestSubmit();
        });
    }

    function renderForecastChart() {
        const canvas = document.getElementById("forecastChart");
        const dataTable = document.getElementById("forecastChartData");

        if (!canvas || !dataTable) {
            return;
        }

        const chartStatus = document.getElementById("forecastChartStatus");
        if (typeof window.Chart === "undefined") {
            if (chartStatus) {
                chartStatus.hidden = false;
            }
            return;
        }

        const rows = Array.from(dataTable.querySelectorAll("tbody tr"));
        if (rows.length === 0) {
            if (chartStatus) {
                chartStatus.hidden = false;
            }
            return;
        }

        const points = rows.map(function (row) {
            return {
                date: row.dataset.date,
                p10: Number(row.dataset.p10),
                p50: Number(row.dataset.p50),
                p90: Number(row.dataset.p90)
            };
        });

        const currencyCode = canvas.dataset.currency;
        let currencyFormatter;

        try {
            currencyFormatter = new Intl.NumberFormat(undefined, {
                style: "currency",
                currency: currencyCode
            });
        } catch (error) {
            if (chartStatus) {
                chartStatus.textContent = "The account currency is not supported by this browser.";
                chartStatus.hidden = false;
            }
            return;
        }

        const fractionDigits = currencyFormatter.resolvedOptions().maximumFractionDigits;
        const minorUnitScale = Math.pow(10, fractionDigits);
        const toMajorUnits = function (minorAmount) {
            return minorAmount / minorUnitScale;
        };

        new window.Chart(canvas, {
            type: "line",
            data: {
                labels: points.map(function (point) {
                    return point.date;
                }),
                datasets: [
                    {
                        label: "P90 · Higher range",
                        data: points.map(function (point) {
                            return toMajorUnits(point.p90);
                        }),
                        borderColor: "rgba(76, 145, 110, 0.35)",
                        pointRadius: 0,
                        borderWidth: 1
                    },
                    {
                        label: "P10–P90 · Likely range",
                        data: points.map(function (point) {
                            return toMajorUnits(point.p10);
                        }),
                        borderColor: "rgba(76, 145, 110, 0.35)",
                        backgroundColor: "rgba(76, 145, 110, 0.13)",
                        pointRadius: 0,
                        borderWidth: 1,
                        fill: "-1"
                    },
                    {
                        label: "P50 · Median",
                        data: points.map(function (point) {
                            return toMajorUnits(point.p50);
                        }),
                        borderColor: "#3578b8",
                        backgroundColor: "#3578b8",
                        pointRadius: 0,
                        borderWidth: 2,
                        tension: 0.2
                    }
                ]
            },
            options: {
                responsive: true,
                maintainAspectRatio: false,
                interaction: {
                    intersect: false,
                    mode: "index"
                },
                scales: {
                    x: {
                        ticks: {
                            maxTicksLimit: 8
                        }
                    },
                    y: {
                        ticks: {
                            callback: function (value) {
                                return currencyFormatter.format(value);
                            }
                        }
                    }
                },
                plugins: {
                    tooltip: {
                        callbacks: {
                            label: function (item) {
                                return item.dataset.label + ": "
                                    + currencyFormatter.format(item.parsed.y);
                            }
                        }
                    }
                }
            }
        });
    }

    document.addEventListener("DOMContentLoaded", function () {
        attachAccountSelector();
        renderForecastChart();
    });
}());
