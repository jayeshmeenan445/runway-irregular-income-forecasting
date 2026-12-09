import uvicorn

if __name__ == "__main__":
    uvicorn.run(
        "runway_analytics.main:app",
        host="127.0.0.1",
        port=8091,
        reload=False,
        access_log=False,
    )
