import ReactECharts from "echarts-for-react";

type TrendChartProps = {
  title: string;
  values: number[];
};

export function TrendChart({ title, values }: TrendChartProps) {
  const option = {
    tooltip: { trigger: "axis" },
    xAxis: {
      type: "category",
      data: values.map((_, index) => `T-${values.length - index - 1}`),
      boundaryGap: false,
    },
    yAxis: { type: "value", scale: true },
    series: [
      {
        name: title,
        type: "line",
        smooth: true,
        areaStyle: {},
        data: values,
      },
    ],
  };

  return <ReactECharts option={option} style={{ height: 280 }} />;
}
