"use client"

import { AiValidationResponse } from "@/types"
import { CheckCircle2, AlertTriangle, XCircle, FlaskConical, Wrench, Package, Info } from "lucide-react"
import { Badge } from "@/components/ui/badge"

const categoryIcon = {
  test: FlaskConical,
  equipment: Wrench,
  resource: Package,
}

const verdictConfig = {
  APPROPRIATE: {
    label: "Appropriate",
    className: "bg-success-100 text-success-700 border-success-300",
    icon: CheckCircle2,
  },
  UNNECESSARY: {
    label: "Unnecessary",
    className: "bg-warning-100 text-warning-700 border-warning-300",
    icon: AlertTriangle,
  },
}

const statusBanner = {
  OK: {
    bg: "bg-success-50 border-success-200",
    icon: CheckCircle2,
    iconClass: "text-success-600",
    textClass: "text-success-800",
  },
  WARNINGS: {
    bg: "bg-warning-50 border-warning-200",
    icon: AlertTriangle,
    iconClass: "text-warning-600",
    textClass: "text-warning-800",
  },
  ERROR: {
    bg: "bg-danger-50 border-danger-200",
    icon: XCircle,
    iconClass: "text-danger-600",
    textClass: "text-danger-800",
  },
}

interface AiValidationPanelProps {
  result: AiValidationResponse
}

export function AiValidationPanel({ result }: AiValidationPanelProps) {
  const banner = statusBanner[result.status] ?? statusBanner.ERROR
  const BannerIcon = banner.icon

  return (
    <div className="space-y-3 rounded-lg border border-neutral-200 p-4 bg-neutral-50">
      <div className="flex items-center gap-2">
        <Info className="h-4 w-4 text-primary-500 shrink-0" />
        <h4 className="text-sm font-semibold text-neutral-800">AI Validation Result</h4>
      </div>

      {/* Summary banner */}
      <div className={`flex items-start gap-2 rounded-md border px-3 py-2.5 ${banner.bg}`}>
        <BannerIcon className={`h-4 w-4 mt-0.5 shrink-0 ${banner.iconClass}`} />
        <p className={`text-sm ${banner.textClass}`}>{result.summary}</p>
      </div>

      {/* Per-item verdicts */}
      {result.items.length > 0 && (
        <div className="space-y-1.5">
          {result.items.map((item, i) => {
            const cfg = verdictConfig[item.verdict] ?? verdictConfig.UNNECESSARY
            const VerdictIcon = cfg.icon
            const CatIcon = categoryIcon[item.category] ?? FlaskConical

            return (
              <div key={i} className="flex items-start gap-3 rounded-md bg-white border border-neutral-200 px-3 py-2.5">
                <CatIcon className="h-4 w-4 text-neutral-400 shrink-0 mt-0.5" />
                <div className="flex-1 min-w-0">
                  <p className="text-sm font-medium text-neutral-800">{item.name}</p>
                  <p className="text-xs text-neutral-500 mt-0.5">{item.reason}</p>
                </div>
                <Badge className={`shrink-0 flex items-center gap-1 text-xs border ${cfg.className}`}>
                  <VerdictIcon className="h-3 w-3" />
                  {cfg.label}
                </Badge>
              </div>
            )
          })}
        </div>
      )}

      {/* Missing items */}
      {result.missing.length > 0 && (
        <div className="space-y-1.5">
          <p className="text-xs font-semibold text-danger-700 uppercase tracking-wide">Missing from order</p>
          {result.missing.map((item, i) => (
            <div key={i} className="flex items-start gap-3 rounded-md bg-danger-50 border border-danger-200 px-3 py-2.5">
              <XCircle className="h-4 w-4 text-danger-500 shrink-0 mt-0.5" />
              <div className="flex-1 min-w-0">
                <p className="text-sm font-medium text-danger-800">{item.name}</p>
                <p className="text-xs text-danger-600 mt-0.5">{item.reason}</p>
              </div>
            </div>
          ))}
        </div>
      )}

      <p className="text-xs text-neutral-400 italic">
        AI validation is advisory — review findings before saving.
      </p>
    </div>
  )
}
