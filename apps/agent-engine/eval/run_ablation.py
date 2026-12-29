import asyncio
import json
from pathlib import Path

from eval.adapters import BaselineAdapter, GuardedAdapter
from eval.dataset import load_cases
from eval.models import to_primitive
from eval.report import run_ablation, write_report


async def main() -> None:
    """运行基线与 Guarded 变体并生成 JSON/Markdown 报告。"""
    report = await run_ablation(
        load_cases(),
        {
            "baseline_llm_basic_tools": BaselineAdapter(),
            "harness_fastpath_topk_idempotency": GuardedAdapter(),
        },
    )
    output_dir = Path(__file__).resolve().parent
    write_report(report, output_dir / "report.json", output_dir / "REPORT.md")
    print(json.dumps({"dataset_size": report.dataset_size, "variants": to_primitive(report.variants)}, ensure_ascii=False))


if __name__ == "__main__":
    asyncio.run(main())
