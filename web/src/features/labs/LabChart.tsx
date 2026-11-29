import { useMemo } from 'react';
import { useTranslation } from 'react-i18next';
import type { LabSeriesDto } from '../../api/types.gen';
import { EChart, type ChartOption } from '../../components/EChart';
import { currentLocale } from '../../i18n';
import { formatDateShort, timeOf } from '../../lib/dates';
import { comparatorSymbol, formatNumber } from '../../lib/labs';

const CONTEXT_HEX: Record<string, string> = { BASELINE: '#12b886', ACUTE: '#fa5252', ROUTINE: '#868e96' };

function escapeHtml(text: string): string {
  return text.replace(/[&<>"']/g, (char) => `&#${char.charCodeAt(0)};`);
}

/** Values over time, coloured by context; the reference band comes from the newest value that has one. */
export function LabChart({ series }: { series: LabSeriesDto }) {
  const { t } = useTranslation();
  const locale = currentLocale();
  const option = useMemo<ChartOption>(() => {
    const points = [...series.points].sort((a, b) => a.time - b.time);
    const withReference = [...points].reverse().find((point) => point.refLow !== null || point.refHigh !== null);
    const values = points.map((point) => point.value);
    const max = Math.max(...values, withReference?.refHigh ?? 0);
    const band = withReference
      ? [[{ yAxis: withReference.refLow ?? 0 }, { yAxis: withReference.refHigh ?? max * 1.2 }]]
      : [];
    const unit = series.unit ?? '';
    return {
      grid: { left: 48, right: 20, top: 28, bottom: 36 },
      tooltip: {
        trigger: 'item',
        formatter: (params: { dataIndex: number }) => {
          const point = points[params.dataIndex];
          if (!point) return '';
          const value = `${comparatorSymbol(point.comparator)} ${formatNumber(point.value, locale)}`.trim();
          const when = `${formatDateShort(point.date, locale)}${point.timed ? ` ${timeOf(point.time)}` : ''}`;
          const converted = point.converted ? ` (${t('labs.converted')})` : '';
          return `${escapeHtml(when)}<br/><b>${escapeHtml(value)} ${escapeHtml(unit)}</b>${escapeHtml(converted)}<br/>${escapeHtml(t(`labs.contexts.${point.context}`))}`;
        },
      },
      xAxis: {
        type: 'time',
        boundaryGap: ['4%', '4%'],
        axisLabel: {
          hideOverlap: true,
          formatter: (value: number) => new Intl.DateTimeFormat(locale, { day: '2-digit', month: '2-digit', year: '2-digit' }).format(value),
        },
      },
      yAxis: { type: 'value', name: unit, scale: true, min: (extent: { min: number }) => Math.min(0, extent.min) },
      series: [
        {
          type: 'line',
          data: points.map((point) => ({
            value: [point.time, point.value],
            symbol: point.comparator ? 'triangle' : 'circle',
            symbolSize: point.context === 'ACUTE' ? 12 : 9,
            itemStyle: { color: CONTEXT_HEX[point.context] ?? CONTEXT_HEX.ROUTINE },
          })),
          lineStyle: { color: '#adb5bd', width: 1.5 },
          markArea: band.length > 0 ? { silent: true, itemStyle: { color: 'rgba(18, 184, 134, 0.10)' }, data: band } : undefined,
        },
      ],
    };
  }, [series, locale, t]);
  return <EChart option={option} height={260} />;
}
